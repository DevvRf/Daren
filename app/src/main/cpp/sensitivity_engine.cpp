#include <jni.h>
#include <linux/input.h>
#include <linux/uinput.h>
#include <sys/ioctl.h>
#include <sys/inotify.h>
#include <poll.h>
#include <fcntl.h>
#include <unistd.h>
#include <dirent.h>
#include <atomic>
#include <algorithm>
#include <array>
#include <cerrno>
#include <cmath>
#include <climits>
#include <cstdint>
#include <cstring>
#include <fstream>
#include <mutex>
#include <regex>
#include <string>
#include <time.h>

namespace {
std::atomic<bool> g_stop{false};
std::atomic<int> g_status{0};
std::mutex g_error_mutex;
std::string g_error = "idle";

constexpr int kMaxSlots = 64;
constexpr int kMaxPacketEvents = 512;
constexpr int kSyntheticMoveIntervalUs = 8333; // about 120 Hz
constexpr int kSmoothTickIntervalUs = 8333;    // smoothing catch-up tick, about 120 Hz
constexpr double kMaxSmoothTauUs = 60000.0;    // smoothing 100% = 60 ms time constant
constexpr double kEdgeWrapMargin = 0.04;       // restart the synthetic contact 4% before the screen edge
constexpr bool kWrapDragAtEdge = true;         // keep pulling upward after the top edge is reached

struct Config {
    bool enabled = false;
    bool engineRequired = false;
    bool accel = false;
    bool dragEnabled = false;
    float smoothing = 0.f; // 0..1, exponential low-pass on scaled touch position
    float sx = 1.f;
    float sy = 1.f;
    float gain = 1.f;
    float vmax = 3.f;
    int mode = 2;
    float cx = 540.f;
    float cy = 1200.f;
    float radius = 300.f;
    int sw = 1080;
    int sh = 2400;
    int rotation = 0;
    int dragStrength = 3;
    int dragScreenW = 1080;
    int dragScreenH = 2400;
    int dragRotation = 0;
    float dragCx = .5f;
    float dragCy = .5f;
    float dragRadiusPx = 60.f;
};

struct Slot {
    bool active = false;
    bool pending = false;
    bool inArea = false;
    bool dragTrigger = false;
    bool pendingHasX = false;
    bool pendingHasY = false;
    int tracking = -1;
    int rawX = 0;
    int rawY = 0;
    int previousX = 0;
    int previousY = 0;
    double virtualX = 0.0;  // target position after sensitivity scaling
    double virtualY = 0.0;
    double outX = 0.0;      // smoothed position that actually follows the target
    double outY = 0.0;
    int sentX = 0;          // last X/Y value written to the virtual device for this slot
    int sentY = 0;
    int64_t smoothTimeUs = 0;
    int64_t previousTimeUs = 0;
    Config config{};
};

void status(const std::string& message, int code) {
    std::lock_guard<std::mutex> guard(g_error_mutex);
    g_error = message;
    g_status.store(code);
}

std::string readConfig(const char* path) {
    std::ifstream file(path, std::ios::binary);
    if (!file) return {};
    std::string contents((std::istreambuf_iterator<char>(file)), {});
    if (contents.size() > 4096) return {};
    return contents;
}

std::string strVal(const std::string& source, const std::string& key, const std::string& fallback) {
    std::regex pattern("\\\"" + key + "\\\"\\s*:\\s*\\\"([^\\\"]*)\\\"");
    std::smatch match;
    return std::regex_search(source, match, pattern) ? match[1].str() : fallback;
}

double numVal(const std::string& source, const std::string& key, double fallback) {
    std::regex pattern("\\\"" + key + "\\\"\\s*:\\s*(-?[0-9]+(\\.[0-9]+)?)");
    std::smatch match;
    return std::regex_search(source, match, pattern) ? std::stod(match[1].str()) : fallback;
}

bool boolVal(const std::string& source, const std::string& key, bool fallback) {
    std::regex pattern("\\\"" + key + "\\\"\\s*:\\s*(true|false)");
    std::smatch match;
    return std::regex_search(source, match, pattern) ? match[1].str() == "true" : fallback;
}

bool loadConfig(const char* path, Config& output) {
    const std::string source = readConfig(path);
    if (source.empty() || source.find("\"version\"") == std::string::npos ||
        source.find("\"enabled\"") == std::string::npos ||
        source.find("\"sx\"") == std::string::npos ||
        source.find("\"sy\"") == std::string::npos ||
        source.find("\"mode\"") == std::string::npos) {
        return false;
    }

    Config next;
    next.enabled = boolVal(source, "enabled", false);
    next.accel = boolVal(source, "accel", false);
    next.sx = std::clamp(static_cast<float>(numVal(source, "sx", 1.0)), .5f, 5.f);
    next.sy = std::clamp(static_cast<float>(numVal(source, "sy", 1.0)), .5f, 5.f);
    next.gain = std::clamp(static_cast<float>(numVal(source, "accelGain", 1.0)), 0.f, 3.f);
    next.vmax = std::clamp(static_cast<float>(numVal(source, "accelVMax", 3.0)), .1f, 20.f);
    next.smoothing = std::clamp(static_cast<float>(numVal(source, "smoothing", 0.0)) / 100.f, 0.f, 1.f);

    const std::string mode = strVal(source, "mode", "all");
    if (mode == "left") next.mode = 0;
    else if (mode == "right") next.mode = 1;
    else if (mode == "all") next.mode = 2;
    else if (mode == "focus") next.mode = 3;
    else return false;

    next.cx = static_cast<float>(numVal(source, "cx", 540.0));
    next.cy = static_cast<float>(numVal(source, "cy", 1200.0));
    next.radius = std::clamp(static_cast<float>(numVal(source, "r", 300.0)), 1.f, 20000.f);
    next.sw = static_cast<int>(std::clamp(numVal(source, "screenW", 1080.0), 1.0, 20000.0));
    next.sh = static_cast<int>(std::clamp(numVal(source, "screenH", 2400.0), 1.0, 20000.0));
    next.rotation = static_cast<int>(std::clamp(numVal(source, "rotation", 0.0), 0.0, 3.0));
    next.engineRequired = boolVal(source, "engineRequired", next.enabled);

    // Drag is an independent contact generated by the same physical-touch owner.
    // The separate drag.json file is atomically replaced by DragShellMain.
    const std::string configPath(path);
    const size_t slash = configPath.find_last_of('/');
    const std::string dragPath = slash == std::string::npos
        ? "drag.json"
        : configPath.substr(0, slash + 1) + "drag.json";
    const std::string dragSource = readConfig(dragPath.c_str());
    if (!dragSource.empty()) {
        next.dragEnabled = boolVal(dragSource, "enabled", false);
        next.dragStrength = static_cast<int>(std::clamp(numVal(dragSource, "strength", 3.0), 1.0, 100.0));
        next.dragCx = static_cast<float>(std::clamp(numVal(dragSource, "x", .5), .02, .98));
        next.dragCy = static_cast<float>(std::clamp(numVal(dragSource, "y", .5), .02, .98));
        next.dragRadiusPx = std::clamp(static_cast<float>(numVal(dragSource, "sizePx", 120.0) / 2.0), 10.f, 1500.f);
        next.dragScreenW = static_cast<int>(std::clamp(numVal(dragSource, "screenW", next.sw), 1.0, 20000.0));
        next.dragScreenH = static_cast<int>(std::clamp(numVal(dragSource, "screenH", next.sh), 1.0, 20000.0));
        next.dragRotation = static_cast<int>(std::clamp(numVal(dragSource, "rotation", next.rotation), 0.0, 3.0));
    }

    output = next;
    return true;
}

bool bit(const unsigned long* bits, int index) {
    return (bits[index / (8 * sizeof(unsigned long))] >> (index % (8 * sizeof(unsigned long)))) & 1UL;
}

struct TouchInfo {
    int fd = -1;
    int minX = 0;
    int maxX = 0;
    int minY = 0;
    int maxY = 0;
    int minSlot = 0;
    int maxSlot = 9;
    int minTracking = 0;
    int maxTracking = 65535;
};

TouchInfo findTouch(int screenW, int screenH, int rotation) {
    TouchInfo result;
    DIR* directory = opendir("/dev/input");
    if (!directory) return result;

    int bestFd = -1;
    long bestScore = LONG_MAX;
    dirent* entry;
    while ((entry = readdir(directory)) != nullptr) {
        if (std::strncmp(entry->d_name, "event", 5) != 0) continue;
        const std::string path = "/dev/input/" + std::string(entry->d_name);
        const int fd = open(path.c_str(), O_RDONLY | O_CLOEXEC | O_NONBLOCK);
        if (fd < 0) continue;

        unsigned long eventBits[(EV_MAX + 8 * sizeof(long)) / (8 * sizeof(long))]{};
        unsigned long absBits[(ABS_MAX + 8 * sizeof(long)) / (8 * sizeof(long))]{};
        unsigned long properties[(INPUT_PROP_MAX + 8 * sizeof(long)) / (8 * sizeof(long))]{};
        const bool compatible =
            ioctl(fd, EVIOCGBIT(0, sizeof(eventBits)), eventBits) >= 0 &&
            bit(eventBits, EV_ABS) &&
            ioctl(fd, EVIOCGBIT(EV_ABS, sizeof(absBits)), absBits) >= 0 &&
            bit(absBits, ABS_MT_POSITION_X) && bit(absBits, ABS_MT_POSITION_Y) &&
            bit(absBits, ABS_MT_SLOT) && bit(absBits, ABS_MT_TRACKING_ID) &&
            ioctl(fd, EVIOCGPROP(sizeof(properties)), properties) >= 0 &&
            bit(properties, INPUT_PROP_DIRECT);
        if (!compatible) {
            close(fd);
            continue;
        }

        input_absinfo x{};
        input_absinfo y{};
        input_absinfo slot{};
        input_absinfo tracking{};
        if (ioctl(fd, EVIOCGABS(ABS_MT_POSITION_X), &x) < 0 ||
            ioctl(fd, EVIOCGABS(ABS_MT_POSITION_Y), &y) < 0 ||
            ioctl(fd, EVIOCGABS(ABS_MT_SLOT), &slot) < 0) {
            close(fd);
            continue;
        }
        if (ioctl(fd, EVIOCGABS(ABS_MT_TRACKING_ID), &tracking) < 0) {
            close(fd);
            continue;
        }
        if (slot.maximum < slot.minimum || slot.maximum >= kMaxSlots - 1) {
            close(fd);
            continue;
        }

        const double targetAspect = (rotation % 2)
            ? static_cast<double>(screenH) / std::max(1, screenW)
            : static_cast<double>(screenW) / std::max(1, screenH);
        const double deviceAspect = static_cast<double>(x.maximum - x.minimum) /
            std::max(1, y.maximum - y.minimum);
        const long score = static_cast<long>(std::abs(deviceAspect - targetAspect) * 1000000.0);
        if (score < bestScore) {
            if (bestFd >= 0) close(bestFd);
            bestFd = fd;
            bestScore = score;
            result.fd = fd;
            result.minX = x.minimum;
            result.maxX = x.maximum;
            result.minY = y.minimum;
            result.maxY = y.maximum;
            result.minSlot = slot.minimum;
            result.maxSlot = slot.maximum;
            result.minTracking = tracking.minimum;
            result.maxTracking = tracking.maximum;
        } else {
            close(fd);
        }
    }
    closedir(directory);
    return result;
}

int createVirtualTouch(int sourceFd, int syntheticSlot) {
    // Non-blocking writes ensure a stalled virtual device cannot leave the real
    // touchscreen grabbed indefinitely; any EAGAIN is handled as a fatal clean stop.
    int virtualFd = open("/dev/uinput", O_WRONLY | O_NONBLOCK | O_CLOEXEC);
    if (virtualFd < 0) virtualFd = open("/dev/input/uinput", O_WRONLY | O_NONBLOCK | O_CLOEXEC);
    if (virtualFd < 0) return -1;

    unsigned long eventBits[(EV_MAX + 8 * sizeof(long)) / (8 * sizeof(long))]{};
    if (ioctl(sourceFd, EVIOCGBIT(0, sizeof(eventBits)), eventBits) < 0) {
        close(virtualFd);
        return -1;
    }
    for (int type = 0; type <= EV_MAX; ++type) {
        if (bit(eventBits, type)) ioctl(virtualFd, UI_SET_EVBIT, type);
    }

    unsigned long keyBits[(KEY_MAX + 8 * sizeof(long)) / (8 * sizeof(long))]{};
    if (bit(eventBits, EV_KEY) && ioctl(sourceFd, EVIOCGBIT(EV_KEY, sizeof(keyBits)), keyBits) >= 0) {
        for (int key = 0; key <= KEY_MAX; ++key) {
            if (bit(keyBits, key)) ioctl(virtualFd, UI_SET_KEYBIT, key);
        }
    }

    unsigned long absBits[(ABS_MAX + 8 * sizeof(long)) / (8 * sizeof(long))]{};
    if (bit(eventBits, EV_ABS) && ioctl(sourceFd, EVIOCGBIT(EV_ABS, sizeof(absBits)), absBits) >= 0) {
        for (int axis = 0; axis <= ABS_MAX; ++axis) {
            if (bit(absBits, axis)) ioctl(virtualFd, UI_SET_ABSBIT, axis);
        }
    }

    ioctl(virtualFd, UI_SET_PROPBIT, INPUT_PROP_DIRECT);
    bool xConfigured = false;
    bool yConfigured = false;
    bool slotConfigured = false;
    bool trackingConfigured = false;
    for (int axis = 0; axis <= ABS_MAX; ++axis) {
        if (!bit(absBits, axis)) continue;
        input_absinfo info{};
        if (ioctl(sourceFd, EVIOCGABS(axis), &info) < 0) continue;
        if (axis == ABS_MT_SLOT) info.maximum = syntheticSlot;
        uinput_abs_setup axisSetup{};
        axisSetup.code = static_cast<uint16_t>(axis);
        axisSetup.absinfo = info;
        const bool configured = ioctl(virtualFd, UI_ABS_SETUP, &axisSetup) == 0;
        if (axis == ABS_MT_POSITION_X) xConfigured = configured;
        if (axis == ABS_MT_POSITION_Y) yConfigured = configured;
        if (axis == ABS_MT_SLOT) slotConfigured = configured;
        if (axis == ABS_MT_TRACKING_ID) trackingConfigured = configured;
    }
    // Do not grab the physical input unless the virtual device can reproduce
    // the essential MT-B axes and the one spare slot required by Hold-to-Drag.
    if (!xConfigured || !yConfigured || !slotConfigured || !trackingConfigured) {
        close(virtualFd);
        return -1;
    }

    input_id id{};
    ioctl(sourceFd, EVIOCGID, &id);
    uinput_setup setup{};
    setup.id = id;
    std::strncpy(setup.name, "Game Suite Virtual Touch", UINPUT_MAX_NAME_SIZE - 1);
    setup.ff_effects_max = 0;
    if (ioctl(virtualFd, UI_DEV_SETUP, &setup) < 0 || ioctl(virtualFd, UI_DEV_CREATE) < 0) {
        close(virtualFd);
        return -1;
    }
    usleep(150000);
    return virtualFd;
}

bool inSensitivityArea(const Config& config, int x, int y,
                       int minX, int maxX, int minY, int maxY) {
    const float rx = static_cast<float>(x - minX) / std::max(1, maxX - minX);
    const float ry = static_cast<float>(y - minY) / std::max(1, maxY - minY);
    float sx = rx;
    float sy = ry;
    switch (config.rotation) {
        case 1: sx = ry; sy = 1.f - rx; break;
        case 2: sx = 1.f - rx; sy = 1.f - ry; break;
        case 3: sx = 1.f - ry; sy = rx; break;
        default: break;
    }
    if (config.mode == 2) return true;
    if (config.mode == 0) return sx < .5f;
    if (config.mode == 1) return sx >= .5f;
    const float dx = sx * config.sw - config.cx;
    const float dy = sy * config.sh - config.cy;
    return dx * dx + dy * dy <= config.radius * config.radius;
}

bool inDragZone(const Config& config, int x, int y,
                int minX, int maxX, int minY, int maxY) {
    if (!config.dragEnabled) return false;
    const float rx = static_cast<float>(x - minX) / std::max(1, maxX - minX);
    const float ry = static_cast<float>(y - minY) / std::max(1, maxY - minY);
    float sx = rx;
    float sy = ry;
    switch (config.dragRotation) {
        case 1: sx = ry; sy = 1.f - rx; break;
        case 2: sx = 1.f - rx; sy = 1.f - ry; break;
        case 3: sx = 1.f - ry; sy = rx; break;
        default: break;
    }
    const float dx = (sx - config.dragCx) * config.dragScreenW;
    const float dy = (sy - config.dragCy) * config.dragScreenH;
    return dx * dx + dy * dy <= config.dragRadiusPx * config.dragRadiusPx;
}

int64_t monotonicMicros() {
    timespec value{};
    clock_gettime(CLOCK_MONOTONIC, &value);
    return static_cast<int64_t>(value.tv_sec) * 1000000LL + value.tv_nsec / 1000LL;
}

bool writeInputEvent(int fd, uint16_t type, uint16_t code, int32_t value) {
    input_event event{};
    event.type = type;
    event.code = code;
    event.value = value;
    const ssize_t written = write(fd, &event, sizeof(event));
    return written == static_cast<ssize_t>(sizeof(event));
}

bool writeSync(int fd) {
    return writeInputEvent(fd, EV_SYN, SYN_REPORT, 0);
}

int chooseTrackingId(const std::array<Slot, kMaxSlots>& slots,
                     int minTracking, int maxTracking, int& cursor) {
    if (maxTracking < minTracking) return -1;
    const int range = maxTracking - minTracking + 1;
    const int attempts = std::min(range, kMaxSlots + 2);
    for (int attempt = 0; attempt < attempts; ++attempt) {
        // Physical drivers count upward from the bottom of the range, so the synthetic
        // contact allocates downward from the top to avoid duplicate tracking IDs.
        if (cursor < minTracking || cursor > maxTracking) cursor = maxTracking;
        const int candidate = cursor--;
        bool used = false;
        for (const Slot& slot : slots) {
            if (slot.active && slot.tracking == candidate) {
                used = true;
                break;
            }
        }
        if (!used) return candidate;
    }
    return -1;
}

struct SyntheticDrag {
    bool active = false;
    bool needRestart = false;
    int trackingId = -1;
    int slot = -1;
    int triggerSlot = -1;
    double x = 0.0;
    double y = 0.0;
    double originX = 0.0;
    double originY = 0.0;
    int rotation = 0;
    int screenH = 2400;
    int rawXRange = 1;
    int rawYRange = 1;
    int64_t lastUpdateUs = 0;
    int64_t fractionalRaw = 0;
};

// The virtual device keeps ONE "current slot". Every write to the synthetic slot moves it, and
// the physical driver does not repeat ABS_MT_SLOT for the finger that is already current. If the
// current slot is not put back, the next physical X/Y/TRACKING_ID event lands on the synthetic
// contact: the real finger freezes and its release never arrives (stuck tap). So every synthetic
// frame ends by restoring the slot the physical stream believes is current.
bool releaseSyntheticDrag(int virtualFd, SyntheticDrag& drag, int restoreSlotValue) {
    if (!drag.active) return true;
    const bool slotOk = writeInputEvent(virtualFd, EV_ABS, ABS_MT_SLOT, drag.slot);
    const bool trackingOk = writeInputEvent(virtualFd, EV_ABS, ABS_MT_TRACKING_ID, -1);
    const bool restoreOk = writeInputEvent(virtualFd, EV_ABS, ABS_MT_SLOT, restoreSlotValue);
    const bool syncOk = writeSync(virtualFd);
    drag.active = false;
    drag.needRestart = false;
    drag.trackingId = -1;
    drag.triggerSlot = -1;
    return slotOk && trackingOk && restoreOk && syncOk;
}

bool startSyntheticDrag(int virtualFd, SyntheticDrag& drag,
                        const std::array<Slot, kMaxSlots>& slots,
                        int syntheticSlot, int minTracking, int maxTracking,
                        int& trackingCursor, int rawX, int rawY,
                        const Config& config, int minX, int maxX, int minY, int maxY,
                        int triggerSlot, int64_t nowUs, int restoreSlotValue) {
    if (drag.active) return false;
    const int trackingId = chooseTrackingId(slots, minTracking, maxTracking, trackingCursor);
    if (trackingId < 0) return false;

    // Mark the virtual pointer active before writing its down packet so a partial
    // write can always be followed by a best-effort tracking-id release.
    drag.active = true;
    drag.needRestart = false;
    drag.trackingId = trackingId;
    drag.slot = syntheticSlot;
    drag.triggerSlot = triggerSlot;
    drag.x = rawX;
    drag.y = rawY;
    drag.originX = rawX;
    drag.originY = rawY;
    drag.rotation = config.dragRotation;
    drag.screenH = std::max(1, config.dragScreenH);
    drag.rawXRange = std::max(1, maxX - minX);
    drag.rawYRange = std::max(1, maxY - minY);
    drag.lastUpdateUs = nowUs;
    drag.fractionalRaw = 0;

    const bool ok =
        writeInputEvent(virtualFd, EV_ABS, ABS_MT_SLOT, syntheticSlot) &&
        writeInputEvent(virtualFd, EV_ABS, ABS_MT_TRACKING_ID, trackingId) &&
        writeInputEvent(virtualFd, EV_ABS, ABS_MT_POSITION_X, rawX) &&
        writeInputEvent(virtualFd, EV_ABS, ABS_MT_POSITION_Y, rawY) &&
        writeInputEvent(virtualFd, EV_ABS, ABS_MT_SLOT, restoreSlotValue) &&
        writeSync(virtualFd);
    if (!ok) {
        releaseSyntheticDrag(virtualFd, drag, restoreSlotValue);
        return false;
    }
    return true;
}

bool advanceSyntheticDrag(int virtualFd, SyntheticDrag& drag,
                          const Config& config, int minX, int maxX, int minY, int maxY,
                          int64_t nowUs, int restoreSlotValue) {
    if (!drag.active) return true;
    if (!config.dragEnabled) return releaseSyntheticDrag(virtualFd, drag, restoreSlotValue);
    if (nowUs - drag.lastUpdateUs < kSyntheticMoveIntervalUs) return true;

    const int64_t elapsedUs = std::max<int64_t>(1, nowUs - drag.lastUpdateUs);
    drag.lastUpdateUs = nowUs;
    // Strength is a speed control: 1 ~= 117 px/s, 100 ~= 1,800 px/s.
    const double speedPixelsPerSecond = 100.0 + config.dragStrength * 17.0;
    const int activeAxisRange = (drag.rotation % 2) ? drag.rawXRange : drag.rawYRange;
    const double rawUnitsPerSecond = speedPixelsPerSecond *
        static_cast<double>(activeAxisRange) / std::max(1, drag.screenH);
    const double rawTravel = rawUnitsPerSecond * static_cast<double>(elapsedUs) / 1000000.0;
    drag.fractionalRaw += static_cast<int64_t>(std::llround(rawTravel * 1000.0));
    const int deltaRaw = static_cast<int>(drag.fractionalRaw / 1000);
    drag.fractionalRaw %= 1000;
    if (deltaRaw <= 0) return true;

    const double oldX = drag.x;
    const double oldY = drag.y;
    switch (drag.rotation) {
        case 1: drag.x += deltaRaw; break;  // screen-up maps to raw +X
        case 2: drag.y += deltaRaw; break;  // screen-up maps to raw +Y
        case 3: drag.x -= deltaRaw; break;  // screen-up maps to raw -X
        default: drag.y -= deltaRaw; break; // portrait: screen-up maps to raw -Y
    }
    drag.x = std::clamp(drag.x, static_cast<double>(minX), static_cast<double>(maxX));
    drag.y = std::clamp(drag.y, static_cast<double>(minY), static_cast<double>(maxY));

    // Reached the top of the screen: the main loop lifts this contact and puts it back at its
    // origin so the upward pull keeps going instead of freezing at the edge.
    if (kWrapDragAtEdge) {
        const double marginX = drag.rawXRange * kEdgeWrapMargin;
        const double marginY = drag.rawYRange * kEdgeWrapMargin;
        // Only wrap when the origin has room to travel; a trigger that already sits inside the
        // edge margin would otherwise be re-created every frame.
        switch (drag.rotation) {
            case 1:
                if (drag.x >= maxX - marginX && drag.originX < maxX - marginX * 2) drag.needRestart = true;
                break;
            case 2:
                if (drag.y >= maxY - marginY && drag.originY < maxY - marginY * 2) drag.needRestart = true;
                break;
            case 3:
                if (drag.x <= minX + marginX && drag.originX > minX + marginX * 2) drag.needRestart = true;
                break;
            default:
                if (drag.y <= minY + marginY && drag.originY > minY + marginY * 2) drag.needRestart = true;
                break;
        }
    }
    if (std::abs(drag.x - oldX) < .5 && std::abs(drag.y - oldY) < .5) return true;

    return writeInputEvent(virtualFd, EV_ABS, ABS_MT_SLOT, drag.slot) &&
        writeInputEvent(virtualFd, EV_ABS, ABS_MT_POSITION_X, static_cast<int32_t>(std::lround(drag.x))) &&
        writeInputEvent(virtualFd, EV_ABS, ABS_MT_POSITION_Y, static_cast<int32_t>(std::lround(drag.y))) &&
        writeInputEvent(virtualFd, EV_ABS, ABS_MT_SLOT, restoreSlotValue) &&
        writeSync(virtualFd);
}

// ---- Smoothing -------------------------------------------------------------------------------
// The scaled touch position (virtualX/Y) is the target. outX/outY follow it with an exponential
// low-pass whose time constant comes from the Smoothing slider. A catch-up tick keeps moving the
// output while the finger is paused, and the final position is flushed right before the finger is
// lifted, so smoothing never loses distance and never leaves the contact short of where it ended.
inline bool smoothingActive(const Slot& slot) {
    return slot.active && !slot.pending && slot.config.enabled && slot.inArea &&
           slot.config.smoothing > 0.f;
}

inline int clampRaw(double value, int low, int high) {
    return std::clamp(static_cast<int>(std::lround(value)), low, high);
}

void stepSmoothing(Slot& slot, int64_t nowUs) {
    const double dtUs = static_cast<double>(std::max<int64_t>(0, nowUs - slot.smoothTimeUs));
    slot.smoothTimeUs = nowUs;
    const double tauUs = std::max(1.0, static_cast<double>(slot.config.smoothing) * kMaxSmoothTauUs);
    const double alpha = 1.0 - std::exp(-dtUs / tauUs);
    slot.outX += (slot.virtualX - slot.outX) * alpha;
    slot.outY += (slot.virtualY - slot.outY) * alpha;
    if (std::hypot(slot.virtualX - slot.outX, slot.virtualY - slot.outY) < .6) {
        slot.outX = slot.virtualX;
        slot.outY = slot.virtualY;
    }
}

bool smoothingPending(const std::array<Slot, kMaxSlots>& slots, int minX, int maxX, int minY, int maxY) {
    for (const Slot& slot : slots) {
        if (!smoothingActive(slot)) continue;
        if (clampRaw(slot.outX, minX, maxX) != slot.sentX || clampRaw(slot.outY, minY, maxY) != slot.sentY ||
            slot.outX != slot.virtualX || slot.outY != slot.virtualY) return true;
    }
    return false;
}

bool smoothingTick(int virtualFd, std::array<Slot, kMaxSlots>& slots, int minSlot,
                   int minX, int maxX, int minY, int maxY, int64_t nowUs, int restoreSlotValue) {
    bool wrote = false;
    for (int index = 0; index < kMaxSlots; ++index) {
        Slot& slot = slots[index];
        if (!smoothingActive(slot)) continue;
        if (nowUs - slot.smoothTimeUs < kSmoothTickIntervalUs) continue;
        stepSmoothing(slot, nowUs);
        const int ix = clampRaw(slot.outX, minX, maxX);
        const int iy = clampRaw(slot.outY, minY, maxY);
        if (ix == slot.sentX && iy == slot.sentY) continue;
        if (!writeInputEvent(virtualFd, EV_ABS, ABS_MT_SLOT, index + minSlot)) return false;
        if (ix != slot.sentX && !writeInputEvent(virtualFd, EV_ABS, ABS_MT_POSITION_X, ix)) return false;
        if (iy != slot.sentY && !writeInputEvent(virtualFd, EV_ABS, ABS_MT_POSITION_Y, iy)) return false;
        slot.sentX = ix;
        slot.sentY = iy;
        wrote = true;
    }
    if (!wrote) return true;
    return writeInputEvent(virtualFd, EV_ABS, ABS_MT_SLOT, restoreSlotValue) && writeSync(virtualFd);
}

} // namespace

extern "C" JNIEXPORT jint JNICALL
Java_com_gamespace_app_SensitivityNative_nativeRun(JNIEnv* env, jclass, jstring pathJ) {
    const char* path = env->GetStringUTFChars(pathJ, nullptr);
    if (!path) return -1;
    const std::string configPath(path);
    env->ReleaseStringUTFChars(pathJ, path);

    g_stop.store(false);
    status("searching touchscreen", 1);

    Config config;
    if (!loadConfig(configPath.c_str(), config)) {
        status("Konfigurasi Sensitivity tidak valid atau belum tersimpan", -8);
        return -8;
    }

    const TouchInfo touch = findTouch(config.sw, config.sh, config.rotation);
    if (touch.fd < 0) {
        status("Tidak menemukan touchscreen direct dengan slot multitouch kompatibel", -2);
        return -2;
    }
    const int syntheticSlot = touch.maxSlot + 1;
    const int virtualFd = createVirtualTouch(touch.fd, syntheticSlot);
    if (virtualFd < 0) {
        close(touch.fd);
        status("Virtual touchscreen gagal dibuat atau slot multitouch tambahan tidak didukung", -3);
        return -3;
    }

    const size_t slash = configPath.find_last_of('/');
    const std::string configDirectory = slash == std::string::npos ? "." : configPath.substr(0, slash);
    const int notifyFd = inotify_init1(IN_NONBLOCK | IN_CLOEXEC);
    const int watchFd = notifyFd >= 0
        ? inotify_add_watch(notifyFd, configDirectory.c_str(), IN_CLOSE_WRITE | IN_MOVED_TO | IN_CREATE)
        : -1;

    if (ioctl(touch.fd, EVIOCGRAB, 1) < 0) {
        if (watchFd >= 0) inotify_rm_watch(notifyFd, watchFd);
        if (notifyFd >= 0) close(notifyFd);
        ioctl(virtualFd, UI_DEV_DESTROY);
        close(virtualFd);
        close(touch.fd);
        status("EVIOCGRAB ditolak; touchscreen asli tidak diambil alih", -4);
        return -4;
    }

    status("running · shared touch owner + independent Drag contact", 2);
    int terminalCode = 0;
    std::string terminalMessage = "stopped";
    std::array<Slot, kMaxSlots> slots{};
    SyntheticDrag syntheticDrag{};
    // Slot the VIRTUAL device currently has selected, tracked from what was actually forwarded.
    // fwdSlotIndex is the clamped array index, fwdSlotValue the raw ABS_MT_SLOT value.
    int fwdSlotIndex = 0;
    int fwdSlotValue = touch.minSlot;
    int activeDragTriggerSlot = -1;
    int trackingCursor = touch.maxTracking;
    std::array<input_event, kMaxPacketEvents> packet{};
    size_t packetCount = 0;
    int64_t lastConfigReloadUs = 0;

    auto failWrite = [&](const char* what) {
        terminalCode = -6;
        terminalMessage = std::string(what) + ": " + std::strerror(errno);
        status(terminalMessage, terminalCode);
    };

    // The indicator is touch-through, so the physical contact is observed here while
    // the game receives the forwarded stream. Re-scan live slots against the latest
    // drag.json after every SYN_REPORT and config reload. Do not make this depend on
    // the Config snapshot captured when the finger first went down: Drag may have been
    // toggled ON while that same finger was already being held.
    auto tryStartDragFromHeldContacts = [&]() -> bool {
        if (!config.dragEnabled || syntheticDrag.active || activeDragTriggerSlot >= 0) return true;
        for (int index = 0; index < kMaxSlots; ++index) {
            Slot& slot = slots[index];
            if (!slot.active || slot.pending || slot.dragTrigger) continue;

            const bool inside = inDragZone(config, slot.rawX, slot.rawY,
                touch.minX, touch.maxX, touch.minY, touch.maxY);
            if (!inside) continue;

            const int startX = std::clamp(slot.rawX, touch.minX, touch.maxX);
            const int startY = std::clamp(slot.rawY, touch.minY, touch.maxY);
            slot.dragTrigger = true;
            activeDragTriggerSlot = index;
            if (!startSyntheticDrag(virtualFd, syntheticDrag, slots,
                    syntheticSlot, touch.minTracking, touch.maxTracking, trackingCursor,
                    startX, startY, config, touch.minX, touch.maxX, touch.minY, touch.maxY,
                    index, monotonicMicros(), fwdSlotValue)) {
                slot.dragTrigger = false;
                activeDragTriggerSlot = -1;
                terminalCode = -9;
                terminalMessage = "Synthetic contact Drag gagal dibuat; engine dihentikan dengan pelepasan input yang aman";
                status(terminalMessage, terminalCode);
                return false;
            }
            status("running · Drag trigger aktif · synthetic swipe berjalan", 2);
            return true;
        }
        return true;
    };

    while (!g_stop.load()) {
        if (notifyFd >= 0) {
            char events[512];
            if (read(notifyFd, events, sizeof(events)) > 0) lastConfigReloadUs = 0;
        }

        const int64_t nowUs = monotonicMicros();
        if (lastConfigReloadUs == 0 || nowUs - lastConfigReloadUs >= 500000) {
            Config latest;
            if (loadConfig(configPath.c_str(), latest)) config = latest;
            lastConfigReloadUs = nowUs;
        }
        if (!config.dragEnabled && syntheticDrag.active) {
            if (!releaseSyntheticDrag(virtualFd, syntheticDrag, fwdSlotValue)) {
                terminalCode = -6;
                terminalMessage = "Gagal melepas pointer Drag setelah fitur dinonaktifkan";
                break;
            }
            if (activeDragTriggerSlot >= 0 && activeDragTriggerSlot < kMaxSlots) {
                slots[activeDragTriggerSlot].dragTrigger = false;
            }
            activeDragTriggerSlot = -1;
        }

        // Catch a contact that was already held when the Drag config arrived.
        if (!tryStartDragFromHeldContacts()) break;

        const bool needsTick = syntheticDrag.active ||
            smoothingPending(slots, touch.minX, touch.maxX, touch.minY, touch.maxY);
        pollfd descriptor{};
        descriptor.fd = touch.fd;
        descriptor.events = POLLIN;
        const int pollResult = poll(&descriptor, 1, needsTick ? 4 : 24);
        if (pollResult < 0) {
            if (errno == EINTR) continue;
            terminalCode = -5;
            terminalMessage = std::string("poll touchscreen gagal: ") + std::strerror(errno);
            status(terminalMessage, terminalCode);
            break;
        }

        if (pollResult > 0 && (descriptor.revents & (POLLERR | POLLHUP | POLLNVAL))) {
            terminalCode = -5;
            terminalMessage = "Touchscreen terputus dari event device";
            status(terminalMessage, terminalCode);
            break;
        }

        if (pollResult > 0 && (descriptor.revents & POLLIN)) {
            while (!g_stop.load()) {
                input_event event{};
                const ssize_t count = read(touch.fd, &event, sizeof(event));
                if (count < 0) {
                    if (errno == EAGAIN || errno == EINTR) break;
                    terminalCode = -5;
                    terminalMessage = std::string("read touchscreen gagal: ") + std::strerror(errno);
                    status(terminalMessage, terminalCode);
                    break;
                }
                if (count == 0) break;
                if (count != static_cast<ssize_t>(sizeof(event))) continue;

                if (packetCount >= packet.size()) {
                    terminalCode = -7;
                    terminalMessage = "Touch packet terlalu besar; engine dihentikan dengan pelepasan input";
                    status(terminalMessage, terminalCode);
                    break;
                }
                packet[packetCount++] = event;
                if (event.type != EV_SYN || event.code != SYN_REPORT) continue;

                const int64_t packetTimeUs = monotonicMicros();
                std::array<int, kMaxSlots> newX{};
                std::array<int, kMaxSlots> newY{};
                std::array<bool, kMaxSlots> hasX{};
                std::array<bool, kMaxSlots> hasY{};
                // Final smoothed position to flush just before a finger lifts.
                std::array<int, kMaxSlots> flushX{};
                std::array<int, kMaxSlots> flushY{};
                std::array<bool, kMaxSlots> flushNeeded{};
                // The packet may begin with events for the slot that was already current, so the
                // scan must start from the slot the stream was on BEFORE this packet.
                int scanSlot = fwdSlotIndex;
                bool releasedTriggerInPacket = false;

                for (size_t index = 0; index < packetCount; ++index) {
                    const input_event& current = packet[index];
                    if (current.type == EV_ABS && current.code == ABS_MT_SLOT) {
                        scanSlot = std::clamp(current.value - touch.minSlot, 0, kMaxSlots - 1);
                    } else if (current.type == EV_ABS && current.code == ABS_MT_POSITION_X) {
                        newX[scanSlot] = current.value;
                        hasX[scanSlot] = true;
                    } else if (current.type == EV_ABS && current.code == ABS_MT_POSITION_Y) {
                        newY[scanSlot] = current.value;
                        hasY[scanSlot] = true;
                    } else if (current.type == EV_ABS && current.code == ABS_MT_TRACKING_ID) {
                        if (current.value < 0) {
                            if (smoothingActive(slots[scanSlot])) {
                                const Slot& ending = slots[scanSlot];
                                flushX[scanSlot] = clampRaw(ending.virtualX, touch.minX, touch.maxX);
                                flushY[scanSlot] = clampRaw(ending.virtualY, touch.minY, touch.maxY);
                                flushNeeded[scanSlot] = flushX[scanSlot] != ending.sentX ||
                                                        flushY[scanSlot] != ending.sentY;
                            }
                            if (activeDragTriggerSlot == scanSlot) {
                                releasedTriggerInPacket = true;
                                // Free the trigger now (not only when a synthetic contact exists),
                                // otherwise a lift while Drag was inactive would block every
                                // later trigger touch.
                                activeDragTriggerSlot = -1;
                            }
                            slots[scanSlot] = Slot{};
                        } else {
                            slots[scanSlot] = Slot{};
                            slots[scanSlot].active = true;
                            slots[scanSlot].pending = true;
                            slots[scanSlot].tracking = current.value;
                            slots[scanSlot].config = config;
                        }
                    }
                }

                for (int index = 0; index < kMaxSlots; ++index) {
                    Slot& slot = slots[index];
                    if (!slot.active) continue;
                    if (slot.pending) {
                        // Accumulate initial axes across packets. Some digitizers send the
                        // new tracking ID and its X/Y coordinates in separate SYN frames.
                        if (hasX[index]) {
                            slot.rawX = newX[index];
                            slot.pendingHasX = true;
                        }
                        if (hasY[index]) {
                            slot.rawY = newY[index];
                            slot.pendingHasY = true;
                        }
                        if (!slot.pendingHasX || !slot.pendingHasY) continue;
                        slot.previousX = slot.rawX;
                        slot.previousY = slot.rawY;
                        slot.virtualX = slot.rawX;
                        slot.virtualY = slot.rawY;
                        slot.outX = slot.rawX;
                        slot.outY = slot.rawY;
                        slot.sentX = slot.rawX;
                        slot.sentY = slot.rawY;
                        slot.smoothTimeUs = packetTimeUs;
                        slot.previousTimeUs = packetTimeUs;
                        slot.inArea = inSensitivityArea(slot.config, slot.rawX, slot.rawY,
                            touch.minX, touch.maxX, touch.minY, touch.maxY);
                        slot.pending = false;
                    } else if (hasX[index] || hasY[index]) {
                        const int dx = hasX[index] ? newX[index] - slot.previousX : 0;
                        const int dy = hasY[index] ? newY[index] - slot.previousY : 0;
                        const double deltaMs = std::max(1.0,
                            static_cast<double>(packetTimeUs - slot.previousTimeUs) / 1000.0);
                        const double speed = std::hypot(static_cast<double>(dx), static_cast<double>(dy)) / deltaMs;
                        const bool sensitivityActive = slot.config.enabled && slot.inArea;
                        const double acceleration = (sensitivityActive && slot.config.accel)
                            ? 1.0 + slot.config.gain * std::min(speed / std::max(.1f, slot.config.vmax), 1.0)
                            : 1.0;

                        if (sensitivityActive) {
                            const float scaleX = (slot.config.rotation % 2) ? slot.config.sy : slot.config.sx;
                            const float scaleY = (slot.config.rotation % 2) ? slot.config.sx : slot.config.sy;
                            slot.virtualX += dx * scaleX * acceleration;
                            slot.virtualY += dy * scaleY * acceleration;
                            // Keep the target inside the digitizer so it can never wind up
                            // beyond the edge and make the smoothed output run away.
                            slot.virtualX = std::clamp(slot.virtualX, static_cast<double>(touch.minX), static_cast<double>(touch.maxX));
                            slot.virtualY = std::clamp(slot.virtualY, static_cast<double>(touch.minY), static_cast<double>(touch.maxY));
                            if (slot.config.smoothing > 0.f) stepSmoothing(slot, packetTimeUs);
                        } else {
                            if (hasX[index]) slot.virtualX = newX[index];
                            if (hasY[index]) slot.virtualY = newY[index];
                        }
                        if (hasX[index]) {
                            slot.rawX = newX[index];
                            slot.previousX = newX[index];
                        }
                        if (hasY[index]) {
                            slot.rawY = newY[index];
                            slot.previousY = newY[index];
                        }
                        slot.previousTimeUs = packetTimeUs;
                    }
                }

                scanSlot = fwdSlotIndex;
                for (size_t index = 0; index < packetCount; ++index) {
                    input_event outgoing = packet[index];
                    if (outgoing.type == EV_ABS && outgoing.code == ABS_MT_SLOT) {
                        scanSlot = std::clamp(outgoing.value - touch.minSlot, 0, kMaxSlots - 1);
                        fwdSlotIndex = scanSlot;
                        fwdSlotValue = outgoing.value;
                    } else if (outgoing.type == EV_ABS && outgoing.code == ABS_MT_POSITION_X) {
                        Slot& slot = slots[scanSlot];
                        if (slot.active && !slot.pending && slot.config.enabled && slot.inArea) {
                            outgoing.value = smoothingActive(slot)
                                ? clampRaw(slot.outX, touch.minX, touch.maxX)
                                : clampRaw(slot.virtualX, touch.minX, touch.maxX);
                            slot.sentX = outgoing.value;
                        }
                    } else if (outgoing.type == EV_ABS && outgoing.code == ABS_MT_POSITION_Y) {
                        Slot& slot = slots[scanSlot];
                        if (slot.active && !slot.pending && slot.config.enabled && slot.inArea) {
                            outgoing.value = smoothingActive(slot)
                                ? clampRaw(slot.outY, touch.minY, touch.maxY)
                                : clampRaw(slot.virtualY, touch.minY, touch.maxY);
                            slot.sentY = outgoing.value;
                        }
                    } else if (outgoing.type == EV_ABS && outgoing.code == ABS_MT_TRACKING_ID &&
                               outgoing.value < 0 && flushNeeded[scanSlot]) {
                        // Smoothing lag: land the finger on its true end position, as its own
                        // frame, before the touch-up so no distance is lost on release.
                        if (!writeInputEvent(virtualFd, EV_ABS, ABS_MT_POSITION_X, flushX[scanSlot]) ||
                            !writeInputEvent(virtualFd, EV_ABS, ABS_MT_POSITION_Y, flushY[scanSlot]) ||
                            !writeSync(virtualFd)) {
                            failWrite("write uinput gagal (flush smoothing)");
                            break;
                        }
                        flushNeeded[scanSlot] = false;
                    }
                    if (write(virtualFd, &outgoing, sizeof(outgoing)) != static_cast<ssize_t>(sizeof(outgoing))) {
                        failWrite("write uinput gagal");
                        break;
                    }
                }
                packetCount = 0;
                if (terminalCode != 0) break;

                if (releasedTriggerInPacket && syntheticDrag.active) {
                    if (!releaseSyntheticDrag(virtualFd, syntheticDrag, fwdSlotValue)) {
                        terminalCode = -6;
                        terminalMessage = "Gagal melepas pointer Drag saat jari pemicu dilepas";
                        status(terminalMessage, terminalCode);
                        break;
                    }
                }
                if (!tryStartDragFromHeldContacts()) break;
            }
        }

        if (terminalCode != 0) break;

        const int64_t tickUs = monotonicMicros();
        if (syntheticDrag.active && !advanceSyntheticDrag(virtualFd, syntheticDrag, config,
                touch.minX, touch.maxX, touch.minY, touch.maxY, tickUs, fwdSlotValue)) {
            terminalCode = -6;
            terminalMessage = "Gagal memperbarui pointer Drag virtual";
            status(terminalMessage, terminalCode);
            break;
        }
        if (syntheticDrag.active && syntheticDrag.needRestart) {
            // Top edge reached: lift and re-place the contact at its origin (jari tetap menahan).
            const int trigger = syntheticDrag.triggerSlot;
            const double originX = syntheticDrag.originX;
            const double originY = syntheticDrag.originY;
            if (!releaseSyntheticDrag(virtualFd, syntheticDrag, fwdSlotValue)) {
                terminalCode = -6;
                terminalMessage = "Gagal me-reset pointer Drag di tepi layar";
                status(terminalMessage, terminalCode);
                break;
            }
            if (trigger >= 0 && trigger < kMaxSlots && slots[trigger].active && slots[trigger].dragTrigger) {
                if (!startSyntheticDrag(virtualFd, syntheticDrag, slots,
                        syntheticSlot, touch.minTracking, touch.maxTracking, trackingCursor,
                        static_cast<int>(std::lround(originX)), static_cast<int>(std::lround(originY)),
                        config, touch.minX, touch.maxX, touch.minY, touch.maxY,
                        trigger, monotonicMicros(), fwdSlotValue)) {
                    terminalCode = -9;
                    terminalMessage = "Kontak Drag gagal dibuat ulang di tepi layar";
                    status(terminalMessage, terminalCode);
                    break;
                }
            }
        }
        if (!smoothingTick(virtualFd, slots, touch.minSlot, touch.minX, touch.maxX,
                touch.minY, touch.maxY, tickUs, fwdSlotValue)) {
            terminalCode = -6;
            terminalMessage = "Gagal memperbarui posisi smoothing";
            status(terminalMessage, terminalCode);
            break;
        }
    }

    // Best-effort release before un-grabbing the physical touchscreen.
    if (syntheticDrag.active) releaseSyntheticDrag(virtualFd, syntheticDrag, fwdSlotValue);
    ioctl(touch.fd, EVIOCGRAB, 0);
    if (watchFd >= 0) inotify_rm_watch(notifyFd, watchFd);
    if (notifyFd >= 0) close(notifyFd);
    ioctl(virtualFd, UI_DEV_DESTROY);
    close(virtualFd);
    close(touch.fd);
    if (terminalCode == 0) status("stopped", 0);
    else status(terminalMessage, terminalCode);
    return terminalCode;
}

extern "C" JNIEXPORT void JNICALL
Java_com_gamespace_app_SensitivityNative_nativeStop(JNIEnv*, jclass) {
    g_stop.store(true);
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_gamespace_app_SensitivityNative_nativeStatus(JNIEnv* env, jclass) {
    std::lock_guard<std::mutex> guard(g_error_mutex);
    return env->NewStringUTF(g_error.c_str());
}

extern "C" JNIEXPORT jint JNICALL
Java_com_gamespace_app_SensitivityNative_nativeStatusCode(JNIEnv*, jclass) {
    return g_status.load();
}

extern "C" JNIEXPORT void JNICALL
Java_com_gamespace_app_SensitivityNative_nativePrepare(JNIEnv*, jclass) {
    g_stop.store(false);
    status("starting", 0);
}
