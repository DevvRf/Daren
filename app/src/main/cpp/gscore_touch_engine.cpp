#include <jni.h>
#include <linux/input.h>
#include <linux/uinput.h>
#include <sys/ioctl.h>
#include <sys/inotify.h>
#include <poll.h>
#include <sched.h>
#include <sys/resource.h>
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
constexpr size_t kInputReadBatchEvents = 64; // Zayon's active ARM64 touch loop reads 0x600 bytes (1536 B).
constexpr int kSmoothTickIntervalUs = 8333;    // smoothing catch-up tick, about 120 Hz
constexpr double kMaxSmoothTauUs = 60000.0;    // smoothing 100% = 60 ms time constant

struct Config {
    bool enabled = false;
    bool accel = false;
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
    int profileScreenW = 1080;
    int profileScreenH = 2400;
    int profileRotation = 0;
    float density = 1.f;
    bool dragOn = false;
    int64_t dragModifiedAt = 0;
    int dragStrength = 3;
    int dragSize = 120;
    int dragDelayMs = 0;
    float dragX = .72f;
    float dragY = .50f;
    bool stableOn = false;
    int64_t stableModifiedAt = 0;
    int stableStrength = 50;
    int stableSize = 120;
    int stableDelayMs = 100;
    float stableX = .72f;
    float stableY = .50f;
};

struct Slot {
    bool active = false;
    bool pending = false;
    bool inArea = false;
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
    int64_t downTimeUs = 0;
    // Zayon selects exactly one enabled profile at touch-down and retains it until release.
    int profileKind = 0;          // -1 = Drag, +1 = Stable Aim
    int profileStrength = 0;
    int64_t profileStartTimeUs = 0;
    int64_t profileLastTimeUs = 0;
    double profileOffsetX = 0.0;
    double profileOffsetY = 0.0;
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
    next.profileScreenW = static_cast<int>(std::clamp(numVal(source, "profileScreenW", next.sw), 1.0, 20000.0));
    next.profileScreenH = static_cast<int>(std::clamp(numVal(source, "profileScreenH", next.sh), 1.0, 20000.0));
    next.profileRotation = static_cast<int>(std::clamp(numVal(source, "profileRotation", next.rotation), 0.0, 3.0));
    next.density = std::clamp(static_cast<float>(numVal(source, "density", 1.0)), .5f, 5.f);
    next.dragOn = boolVal(source, "dragOn", false);
    next.dragStrength = static_cast<int>(std::clamp(numVal(source, "dragStrength", 3.0), 0.0, 100.0));
    next.dragSize = static_cast<int>(std::clamp(numVal(source, "dragSize", 120.0), 80.0, 220.0));
    next.dragDelayMs = static_cast<int>(std::clamp(numVal(source, "dragDelayMs", 0.0), 0.0, 500.0));
    next.dragX = std::clamp(static_cast<float>(numVal(source, "dragX", .72)), 0.f, 1.f);
    next.dragY = std::clamp(static_cast<float>(numVal(source, "dragY", .50)), 0.f, 1.f);
    next.dragModifiedAt = static_cast<int64_t>(numVal(source, "dragModifiedAt", 0.0));
    next.stableOn = boolVal(source, "stableOn", false);
    next.stableStrength = static_cast<int>(std::clamp(numVal(source, "stableStrength", 50.0), 0.0, 100.0));
    next.stableSize = static_cast<int>(std::clamp(numVal(source, "stableSize", 120.0), 80.0, 220.0));
    next.stableModifiedAt = static_cast<int64_t>(numVal(source, "stableModifiedAt", 0.0));
    next.stableDelayMs = static_cast<int>(std::clamp(numVal(source, "stableDelayMs", 100.0), 0.0, 500.0));
    next.stableX = std::clamp(static_cast<float>(numVal(source, "stableX", .72)), 0.f, 1.f);
    next.stableY = std::clamp(static_cast<float>(numVal(source, "stableY", .50)), 0.f, 1.f);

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
    // the essential MT-B axes required by the Sensitivity virtual device.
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

bool inTouchProfileZone(const Config& config, float centerX, float centerY, int sizeDp,
                        int x, int y, int minX, int maxX, int minY, int maxY) {
    const float rx = static_cast<float>(x - minX) / std::max(1, maxX - minX);
    const float ry = static_cast<float>(y - minY) / std::max(1, maxY - minY);
    float sx = rx;
    float sy = ry;
    switch (config.profileRotation) {
        case 1: sx = ry; sy = 1.f - rx; break;
        case 2: sx = 1.f - rx; sy = 1.f - ry; break;
        case 3: sx = 1.f - ry; sy = rx; break;
        default: break;
    }
    const float dx = (sx - centerX) * config.profileScreenW;
    const float dy = (sy - centerY) * config.profileScreenH;
    const float radius = sizeDp * config.density * .5f;
    return dx * dx + dy * dy <= radius * radius;
}

void promoteTouchProcessingThread() {
    // Match Zayon's low-priority real-time input loop. The loop blocks in poll()
    // between reports, so this is a best-effort latency reduction, not a busy loop.
    sched_param realtime{};
    realtime.sched_priority = 2;
    if (sched_setscheduler(0, SCHED_FIFO, &realtime) == 0) return;

    // Zayon falls back to a higher nice priority when real-time scheduling is denied.
    (void)setpriority(PRIO_PROCESS, 0, -10);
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

// ---- Independent touch-profile movement ------------------------------------------------------
// The scaled touch position (virtualX/Y) is the target. outX/outY follow it with an exponential
// low-pass whose time constant comes from the Smoothing slider. A catch-up tick keeps moving the
// output while the finger is paused, and the final position is flushed right before the finger is
// lifted, so smoothing never loses distance and never leaves the contact short of where it ended.
inline bool smoothingActive(const Slot& slot) {
    return slot.active && !slot.pending && slot.config.enabled &&
        slot.inArea && slot.config.smoothing > 0.f;
}

inline float effectiveSmoothing(const Slot& slot) {
    return std::clamp(
        (slot.config.enabled && slot.inArea) ? slot.config.smoothing : 0.f,
        0.f, 1.f
    );
}

struct TouchProfileSelection {
    int kind = 0;
    int strength = 0;
    int delayMs = 0;
};

bool selectTouchProfile(const Config& config, int x, int y,
                        int minX, int maxX, int minY, int maxY,
                        TouchProfileSelection& selected) {
    const bool dragHit = config.dragOn && inTouchProfileZone(
        config, config.dragX, config.dragY, config.dragSize, x, y,
        minX, maxX, minY, maxY);
    const bool stableHit = config.stableOn && inTouchProfileZone(
        config, config.stableX, config.stableY, config.stableSize, x, y,
        minX, maxX, minY, maxY);

    if (!dragHit && !stableHit) return false;

    // Zayon serializes two matching profiles in ascending modified-time order.
    // Its first matching circle owns the contact for the full touch lifetime.
    const bool stableFirst = stableHit && (!dragHit ||
        config.stableModifiedAt < config.dragModifiedAt);
    if (stableFirst) {
        selected.kind = 1;
        selected.strength = config.stableStrength;
        selected.delayMs = config.stableDelayMs;
    } else {
        selected.kind = -1;
        selected.strength = config.dragStrength;
        selected.delayMs = config.dragDelayMs;
    }
    return true;
}

inline bool touchProfileActive(const Slot& slot) {
    return slot.active && !slot.pending && slot.profileKind != 0;
}

bool stepTouchProfile(Slot& slot, int64_t nowUs, int minX, int maxX, int minY, int maxY) {
    if (!touchProfileActive(slot) || nowUs <= slot.profileStartTimeUs) return false;

    const int64_t elapsedSinceStart = nowUs - slot.profileStartTimeUs;
    const int64_t effectivePrevious = std::max(slot.profileLastTimeUs, slot.profileStartTimeUs);
    const int64_t deltaUs = nowUs - effectivePrevious;
    slot.profileLastTimeUs = nowUs;
    if (deltaUs <= 1) return false;

    // Zayon native: smooth-step ramp over 60,000 microseconds, then a constant
    // per-second drift. Strength is a percentage of five display-heights/widths
    // per second; the signed profile kind selects the direction.
    const double t = std::clamp(static_cast<double>(elapsedSinceStart) / 60000.0, 0.0, 1.0);
    const double ease = t * t * (3.0 - 2.0 * t);
    const double deltaFraction =
        (static_cast<double>(slot.profileStrength) / 100.0) * 5.0 *
        (static_cast<double>(deltaUs) / 1000000.0) * ease *
        static_cast<double>(slot.profileKind);

    double deltaXFraction = 0.0;
    double deltaYFraction = deltaFraction;
    switch (slot.config.profileRotation) {
        case 1: deltaXFraction = -deltaFraction; deltaYFraction = 0.0; break;
        case 2: deltaXFraction = 0.0; deltaYFraction = -deltaFraction; break;
        case 3: deltaXFraction = deltaFraction; deltaYFraction = 0.0; break;
        default: break;
    }

    slot.profileOffsetX += deltaXFraction * static_cast<double>(maxX - minX);
    slot.profileOffsetY += deltaYFraction * static_cast<double>(maxY - minY);
    return true;
}

bool touchProfilePending(const std::array<Slot, kMaxSlots>& slots, int64_t nowUs) {
    for (const Slot& slot : slots) {
        if (!touchProfileActive(slot)) continue;
        if (nowUs > slot.profileStartTimeUs) return true;
    }
    return false;
}

inline int clampRaw(double value, int low, int high) {
    return std::clamp(static_cast<int>(std::lround(value)), low, high);
}

void stepSmoothing(Slot& slot, int64_t nowUs) {
    const double dtUs = static_cast<double>(std::max<int64_t>(0, nowUs - slot.smoothTimeUs));
    slot.smoothTimeUs = nowUs;
    const double tauUs = std::max(1.0, static_cast<double>(effectiveSmoothing(slot)) * kMaxSmoothTauUs);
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
        if (!slot.active || slot.pending) continue;

        bool changed = false;
        if (smoothingActive(slot) && nowUs - slot.smoothTimeUs >= kSmoothTickIntervalUs) {
            stepSmoothing(slot, nowUs);
            changed = true;
        }
        if (touchProfileActive(slot) && stepTouchProfile(slot, nowUs, minX, maxX, minY, maxY)) {
            changed = true;
        }
        if (!changed) continue;

        const double baseX = smoothingActive(slot) ? slot.outX : slot.virtualX;
        const double baseY = smoothingActive(slot) ? slot.outY : slot.virtualY;
        const int ix = clampRaw(baseX + slot.profileOffsetX, minX, maxX);
        const int iy = clampRaw(baseY + slot.profileOffsetY, minY, maxY);
        if (ix == slot.sentX && iy == slot.sentY) continue;
        if (!writeInputEvent(virtualFd, EV_ABS, ABS_MT_SLOT, index + minSlot) ||
            !writeInputEvent(virtualFd, EV_ABS, ABS_MT_POSITION_X, ix) ||
            !writeInputEvent(virtualFd, EV_ABS, ABS_MT_POSITION_Y, iy)) return false;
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

    const TouchInfo touch = findTouch(
        config.profileScreenW, config.profileScreenH, config.profileRotation
    );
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

    promoteTouchProcessingThread();
    status("running · GS-Core Touch Engine v3 (paired XY)", 2);
    int terminalCode = 0;
    std::string terminalMessage = "stopped";
    std::array<Slot, kMaxSlots> slots{};
    // Slot the VIRTUAL device currently has selected, tracked from what was actually forwarded.
    // fwdSlotIndex is the clamped array index, fwdSlotValue the raw ABS_MT_SLOT value.
    int fwdSlotIndex = 0;
    int fwdSlotValue = touch.minSlot;
    std::array<input_event, kMaxPacketEvents> packet{};
    size_t packetCount = 0;
    // Drain evdev in 64-event batches, matching Zayon's 0x600-byte active read loop.
    std::array<input_event, kInputReadBatchEvents> inputReadBuffer{};
    size_t inputReadBufferCount = 0;
    size_t inputReadBufferIndex = 0;
    int64_t lastConfigReloadUs = 0;

    auto failWrite = [&](const char* what) {
        terminalCode = -6;
        terminalMessage = std::string(what) + ": " + std::strerror(errno);
        status(terminalMessage, terminalCode);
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

        const bool needsTick = smoothingPending(slots, touch.minX, touch.maxX, touch.minY, touch.maxY) ||
            touchProfilePending(slots, nowUs);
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
                if (inputReadBufferIndex >= inputReadBufferCount) {
                    const ssize_t count = read(touch.fd, inputReadBuffer.data(), sizeof(inputReadBuffer));
                    if (count < 0) {
                        if (errno == EAGAIN || errno == EINTR) break;
                        terminalCode = -5;
                        terminalMessage = std::string("read touchscreen gagal: ") + std::strerror(errno);
                        status(terminalMessage, terminalCode);
                        break;
                    }
                    if (count == 0) break;
                    if (static_cast<size_t>(count) % sizeof(input_event) != 0U) {
                        terminalCode = -5;
                        terminalMessage = "Pembacaan touchscreen menghasilkan event parsial";
                        status(terminalMessage, terminalCode);
                        break;
                    }
                    inputReadBufferCount = static_cast<size_t>(count) / sizeof(input_event);
                    inputReadBufferIndex = 0;
                }
                const input_event event = inputReadBuffer[inputReadBufferIndex++];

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
                std::array<bool, kMaxSlots> positionChanged{};
                // Final smoothed position to flush just before a finger lifts.
                std::array<int, kMaxSlots> flushX{};
                std::array<int, kMaxSlots> flushY{};
                std::array<bool, kMaxSlots> flushNeeded{};
                // The packet may begin with events for the slot that was already current, so the
                // scan must start from the slot the stream was on BEFORE this packet.
                int scanSlot = fwdSlotIndex;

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
                            Slot& ending = slots[scanSlot];
                            stepTouchProfile(ending, packetTimeUs, touch.minX, touch.maxX, touch.minY, touch.maxY);
                            if (smoothingActive(ending) || touchProfileActive(ending)) {
                                const double baseX = smoothingActive(ending) ? ending.virtualX : ending.virtualX;
                                const double baseY = smoothingActive(ending) ? ending.virtualY : ending.virtualY;
                                flushX[scanSlot] = clampRaw(baseX + ending.profileOffsetX, touch.minX, touch.maxX);
                                flushY[scanSlot] = clampRaw(baseY + ending.profileOffsetY, touch.minY, touch.maxY);
                                flushNeeded[scanSlot] = flushX[scanSlot] != ending.sentX ||
                                                        flushY[scanSlot] != ending.sentY;
                            }
                            slots[scanSlot] = Slot{};
                        } else {
                            slots[scanSlot] = Slot{};
                            slots[scanSlot].active = true;
                            slots[scanSlot].pending = true;
                            slots[scanSlot].tracking = current.value;
                            slots[scanSlot].downTimeUs = packetTimeUs;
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
                        TouchProfileSelection profile;
                        if (selectTouchProfile(slot.config, slot.rawX, slot.rawY,
                                touch.minX, touch.maxX, touch.minY, touch.maxY, profile)) {
                            slot.profileKind = profile.kind;
                            slot.profileStrength = profile.strength;
                            slot.profileStartTimeUs = slot.downTimeUs +
                                static_cast<int64_t>(profile.delayMs) * 1000LL;
                            slot.profileLastTimeUs = slot.profileStartTimeUs;
                        }
                        slot.pending = false;
                        positionChanged[index] = true;
                    } else if (hasX[index] || hasY[index]) {
                        const int dx = hasX[index] ? newX[index] - slot.previousX : 0;
                        const int dy = hasY[index] ? newY[index] - slot.previousY : 0;
                        const double deltaMs = std::max(1.0,
                            static_cast<double>(packetTimeUs - slot.previousTimeUs) / 1000.0);
                        const double speed = std::hypot(static_cast<double>(dx), static_cast<double>(dy)) / deltaMs;
                        const bool sensitivityActive = slot.config.enabled && slot.inArea;
                        stepTouchProfile(slot, packetTimeUs, touch.minX, touch.maxX, touch.minY, touch.maxY);
                        const double acceleration = (sensitivityActive && slot.config.accel)
                            ? 1.0 + slot.config.gain * std::min(speed / std::max(.1f, slot.config.vmax), 1.0)
                            : 1.0;

                        if (sensitivityActive) {
                            const float scaleX = ((slot.config.rotation % 2) ? slot.config.sy : slot.config.sx);
                            const float scaleY = ((slot.config.rotation % 2) ? slot.config.sx : slot.config.sy);
                            const double deltaX = dx * scaleX * acceleration;
                            const double deltaY = dy * scaleY * acceleration;
                            slot.virtualX += deltaX;
                            slot.virtualY += deltaY;
                            slot.virtualX = std::clamp(slot.virtualX, static_cast<double>(touch.minX), static_cast<double>(touch.maxX));
                            slot.virtualY = std::clamp(slot.virtualY, static_cast<double>(touch.minY), static_cast<double>(touch.maxY));
                            if (smoothingActive(slot)) stepSmoothing(slot, packetTimeUs);
                        } else {
                            if (hasX[index]) slot.virtualX = newX[index];
                            if (hasY[index]) slot.virtualY = newY[index];
                        }
                        positionChanged[index] = true;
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
                    // Position axes are emitted below as a coherent X/Y pair per contact.
                    // Forwarding just one source axis at a time can leave downstream readers
                    // with an old coordinate tuple on some vendor touch controllers.
                    if (outgoing.type == EV_SYN && outgoing.code == SYN_REPORT) continue;
                    if (outgoing.type == EV_ABS && outgoing.code == ABS_MT_SLOT) {
                        scanSlot = std::clamp(outgoing.value - touch.minSlot, 0, kMaxSlots - 1);
                        fwdSlotIndex = scanSlot;
                        fwdSlotValue = outgoing.value;
                    } else if (outgoing.type == EV_ABS &&
                               (outgoing.code == ABS_MT_POSITION_X || outgoing.code == ABS_MT_POSITION_Y)) {
                        // Until both coordinates of a new contact are known, preserve the
                        // driver's partial raw axis event. Once initialized, replace position
                        // updates with a coherent paired X/Y write below.
                        const Slot& current = slots[scanSlot];
                        if (!current.active || current.pending) {
                            if (write(virtualFd, &outgoing, sizeof(outgoing)) != static_cast<ssize_t>(sizeof(outgoing))) {
                                failWrite("write uinput gagal (initial raw axis)");
                                break;
                            }
                        }
                        continue;
                    } else if (outgoing.type == EV_ABS && outgoing.code == ABS_MT_TRACKING_ID &&
                               outgoing.value < 0 && flushNeeded[scanSlot]) {
                        // Smoothing lag: land the finger on its true end position, as its own
                        // frame, before the touch-up so no distance is lost on release.
                        if (!writeInputEvent(virtualFd, EV_ABS, ABS_MT_SLOT, scanSlot + touch.minSlot) ||
                            !writeInputEvent(virtualFd, EV_ABS, ABS_MT_POSITION_X, flushX[scanSlot]) ||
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

                if (terminalCode == 0) {
                    bool wroteCoordinates = false;
                    for (int index = 0; index < kMaxSlots; ++index) {
                        if (!positionChanged[index]) continue;
                        const Slot& slot = slots[index];
                        if (!slot.active || slot.pending) continue;

                        const bool transformed = (slot.config.enabled && slot.inArea) || slot.profileKind != 0;
                        const double baseX = smoothingActive(slot) ? slot.outX : slot.virtualX;
                        const double baseY = smoothingActive(slot) ? slot.outY : slot.virtualY;
                        const int outputX = transformed
                            ? clampRaw(baseX + slot.profileOffsetX, touch.minX, touch.maxX)
                            : slot.rawX;
                        const int outputY = transformed
                            ? clampRaw(baseY + slot.profileOffsetY, touch.minY, touch.maxY)
                            : slot.rawY;

                        if (!writeInputEvent(virtualFd, EV_ABS, ABS_MT_SLOT, index + touch.minSlot) ||
                            !writeInputEvent(virtualFd, EV_ABS, ABS_MT_POSITION_X, outputX) ||
                            !writeInputEvent(virtualFd, EV_ABS, ABS_MT_POSITION_Y, outputY)) {
                            failWrite("write uinput gagal (paired XY)");
                            break;
                        }
                        slots[index].sentX = outputX;
                        slots[index].sentY = outputY;
                        wroteCoordinates = true;
                    }
                    // Restore the Protocol-B current slot exactly as it was after the source frame.
                    if (wroteCoordinates &&
                        !writeInputEvent(virtualFd, EV_ABS, ABS_MT_SLOT, fwdSlotValue)) {
                        failWrite("gagal memulihkan slot multitouch setelah paired XY");
                    }
                    if (terminalCode == 0 && !writeSync(virtualFd)) {
                        failWrite("write SYN_REPORT gagal");
                    }
                }
                packetCount = 0;
                if (terminalCode != 0) break;
            }
        }

        if (terminalCode != 0) break;

        const int64_t tickUs = monotonicMicros();
        if (!smoothingTick(virtualFd, slots, touch.minSlot, touch.minX, touch.maxX,
                touch.minY, touch.maxY, tickUs, fwdSlotValue)) {
            terminalCode = -6;
            terminalMessage = "Gagal memperbarui posisi smoothing";
            status(terminalMessage, terminalCode);
            break;
        }
    }

    // Release the physical grab after all pending Sensitivity output has been flushed.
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
    status("stopping · melepas touchscreen", 3);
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
