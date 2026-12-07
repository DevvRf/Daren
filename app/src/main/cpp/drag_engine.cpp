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
#include <vector>

namespace {
std::atomic<bool> g_stop{false};
std::atomic<int> g_status{0};
std::mutex g_status_mutex;
std::string g_status_text = "idle";

constexpr int kMaxSlots = 64;
constexpr int kMaxPacketEvents = 512;
constexpr int kMoveIntervalUs = 8333; // 120 Hz drag trajectory

struct Config {
    bool enabled = false;
    int strength = 3;
    int screenW = 1080;
    int screenH = 2400;
    int rotation = 0;
    float centerX = .5f;
    float centerY = .5f;
    float radiusPx = 60.f;
};

struct Contact {
    bool active = false;
    bool pending = false;
    bool pendingHasX = false;
    bool pendingHasY = false;
    bool suppressed = false;
    int tracking = -1;
    int rawX = 0;
    int rawY = 0;
};

struct TouchInfo {
    int fd = -1;
    int minX = 0;
    int maxX = 0;
    int minY = 0;
    int maxY = 0;
    int minSlot = 0;
    int maxSlot = 9;
    int currentSlot = 0;
    int minTracking = 0;
    int maxTracking = 65535;
};

struct DragContact {
    bool active = false;
    int slot = -1;
    int trackingId = -1;
    int triggerSlot = -1;
    double x = 0.0;
    double y = 0.0;
    int rotation = 0;
    int rawXRange = 1;
    int rawYRange = 1;
    int screenH = 2400;
    int64_t lastMoveUs = 0;
    double fractionalRaw = 0.0;
};

void setStatus(const std::string& value, int code) {
    {
        std::lock_guard<std::mutex> guard(g_status_mutex);
        g_status_text = value;
    }
    g_status.store(code);
}

std::string readFile(const char* path) {
    std::ifstream file(path, std::ios::binary);
    if (!file) return {};
    std::string result((std::istreambuf_iterator<char>(file)), {});
    return result.size() <= 4096 ? result : std::string{};
}

double numberValue(const std::string& source, const std::string& key, double fallback) {
    const std::regex pattern("\\\"" + key + "\\\"\\s*:\\s*(-?[0-9]+(\\.[0-9]+)?)");
    std::smatch match;
    return std::regex_search(source, match, pattern) ? std::stod(match[1].str()) : fallback;
}

bool boolValue(const std::string& source, const std::string& key, bool fallback) {
    const std::regex pattern("\\\"" + key + "\\\"\\s*:\\s*(true|false)");
    std::smatch match;
    return std::regex_search(source, match, pattern) ? match[1].str() == "true" : fallback;
}

bool loadConfig(const char* path, Config& out) {
    const std::string source = readFile(path);
    if (source.empty() || source.find("\"version\"") == std::string::npos ||
        source.find("\"enabled\"") == std::string::npos ||
        source.find("\"sizePx\"") == std::string::npos) return false;

    Config next;
    next.enabled = boolValue(source, "enabled", false);
    next.strength = static_cast<int>(std::clamp(numberValue(source, "strength", 3.0), 1.0, 100.0));
    next.centerX = static_cast<float>(std::clamp(numberValue(source, "x", .5), .001, .999));
    next.centerY = static_cast<float>(std::clamp(numberValue(source, "y", .5), .001, .999));
    const double diameter = std::clamp(numberValue(source, "sizePx", 120.0), 1.0, 3000.0);
    next.radiusPx = static_cast<float>(std::max(1.0, diameter * .5));
    next.screenW = static_cast<int>(std::clamp(numberValue(source, "screenW", 1080.0), 1.0, 20000.0));
    next.screenH = static_cast<int>(std::clamp(numberValue(source, "screenH", 2400.0), 1.0, 20000.0));
    next.rotation = static_cast<int>(std::clamp(numberValue(source, "rotation", 0.0), 0.0, 3.0));
    out = next;
    return true;
}

bool bit(const unsigned long* bits, int index) {
    return (bits[index / (8 * sizeof(unsigned long))] >> (index % (8 * sizeof(unsigned long)))) & 1UL;
}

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
            ioctl(fd, EVIOCGABS(ABS_MT_SLOT), &slot) < 0 ||
            ioctl(fd, EVIOCGABS(ABS_MT_TRACKING_ID), &tracking) < 0 ||
            slot.maximum < slot.minimum || slot.maximum >= kMaxSlots - 1 ||
            x.maximum <= x.minimum || y.maximum <= y.minimum) {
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
            result.currentSlot = std::clamp(slot.value, slot.minimum, slot.maximum);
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
    int fd = open("/dev/uinput", O_WRONLY | O_NONBLOCK | O_CLOEXEC);
    if (fd < 0) fd = open("/dev/input/uinput", O_WRONLY | O_NONBLOCK | O_CLOEXEC);
    if (fd < 0) return -1;

    unsigned long eventBits[(EV_MAX + 8 * sizeof(long)) / (8 * sizeof(long))]{};
    if (ioctl(sourceFd, EVIOCGBIT(0, sizeof(eventBits)), eventBits) < 0) {
        close(fd);
        return -1;
    }
    for (int type = 0; type <= EV_MAX; ++type) {
        if (bit(eventBits, type) && ioctl(fd, UI_SET_EVBIT, type) < 0) {
            close(fd);
            return -1;
        }
    }

    unsigned long keyBits[(KEY_MAX + 8 * sizeof(long)) / (8 * sizeof(long))]{};
    if (bit(eventBits, EV_KEY) && ioctl(sourceFd, EVIOCGBIT(EV_KEY, sizeof(keyBits)), keyBits) >= 0) {
        for (int key = 0; key <= KEY_MAX; ++key) {
            if (bit(keyBits, key)) ioctl(fd, UI_SET_KEYBIT, key);
        }
    }
    unsigned long absBits[(ABS_MAX + 8 * sizeof(long)) / (8 * sizeof(long))]{};
    bool xConfigured = false;
    bool yConfigured = false;
    bool slotConfigured = false;
    bool trackingConfigured = false;
    if (bit(eventBits, EV_ABS) && ioctl(sourceFd, EVIOCGBIT(EV_ABS, sizeof(absBits)), absBits) >= 0) {
        for (int axis = 0; axis <= ABS_MAX; ++axis) {
            if (!bit(absBits, axis)) continue;
            input_absinfo info{};
            if (ioctl(sourceFd, EVIOCGABS(axis), &info) < 0) continue;
            if (axis == ABS_MT_SLOT) info.maximum = syntheticSlot;
            const bool essential = axis == ABS_MT_POSITION_X || axis == ABS_MT_POSITION_Y ||
                axis == ABS_MT_SLOT || axis == ABS_MT_TRACKING_ID;
            const bool bitOk = ioctl(fd, UI_SET_ABSBIT, axis) == 0;
            uinput_abs_setup axisSetup{};
            axisSetup.code = static_cast<uint16_t>(axis);
            axisSetup.absinfo = info;
            const bool setupOk = bitOk && ioctl(fd, UI_ABS_SETUP, &axisSetup) == 0;
            if (essential && !setupOk) {
                close(fd);
                return -1;
            }
            if (axis == ABS_MT_POSITION_X) xConfigured = setupOk;
            if (axis == ABS_MT_POSITION_Y) yConfigured = setupOk;
            if (axis == ABS_MT_SLOT) slotConfigured = setupOk;
            if (axis == ABS_MT_TRACKING_ID) trackingConfigured = setupOk;
        }
    }
    if (!xConfigured || !yConfigured || !slotConfigured || !trackingConfigured) {
        close(fd);
        return -1;
    }

    ioctl(fd, UI_SET_PROPBIT, INPUT_PROP_DIRECT);
    input_id id{};
    ioctl(sourceFd, EVIOCGID, &id);
    uinput_setup setup{};
    setup.id = id;
    std::strncpy(setup.name, "Game Suite Dedicated Drag Touch", UINPUT_MAX_NAME_SIZE - 1);
    if (ioctl(fd, UI_DEV_SETUP, &setup) < 0 || ioctl(fd, UI_DEV_CREATE) < 0) {
        close(fd);
        return -1;
    }
    usleep(100000);
    return fd;
}

bool inDragZone(const Config& config, int x, int y, const TouchInfo& touch) {
    const float rx = static_cast<float>(x - touch.minX) / std::max(1, touch.maxX - touch.minX);
    const float ry = static_cast<float>(y - touch.minY) / std::max(1, touch.maxY - touch.minY);
    float sx = rx;
    float sy = ry;
    switch (config.rotation) {
        case 1: sx = ry; sy = 1.f - rx; break;
        case 2: sx = 1.f - rx; sy = 1.f - ry; break;
        case 3: sx = 1.f - ry; sy = rx; break;
        default: break;
    }
    const float dx = (sx - config.centerX) * config.screenW;
    const float dy = (sy - config.centerY) * config.screenH;
    return dx * dx + dy * dy <= config.radiusPx * config.radiusPx;
}

int64_t monotonicMicros() {
    timespec value{};
    clock_gettime(CLOCK_MONOTONIC, &value);
    return static_cast<int64_t>(value.tv_sec) * 1000000LL + value.tv_nsec / 1000LL;
}

bool writeEvent(int fd, uint16_t type, uint16_t code, int32_t value) {
    input_event event{};
    event.type = type;
    event.code = code;
    event.value = value;
    const ssize_t written = write(fd, &event, sizeof(event));
    return written == static_cast<ssize_t>(sizeof(event));
}

bool writeSync(int fd) { return writeEvent(fd, EV_SYN, SYN_REPORT, 0); }

bool forwardEvent(int fd, const input_event& event) {
    const ssize_t written = write(fd, &event, sizeof(event));
    return written == static_cast<ssize_t>(sizeof(event));
}

int chooseTrackingId(const std::array<Contact, kMaxSlots>& contacts,
                     int minTracking, int maxTracking, int& cursor) {
    if (maxTracking < minTracking) return -1;
    const int range = maxTracking - minTracking + 1;
    const int attempts = std::min(range, kMaxSlots + 2);
    for (int attempt = 0; attempt < attempts; ++attempt) {
        if (cursor < minTracking || cursor > maxTracking) cursor = maxTracking;
        const int candidate = cursor--;
        bool used = false;
        for (const Contact& contact : contacts) {
            if (contact.active && contact.tracking == candidate) {
                used = true;
                break;
            }
        }
        if (!used) return candidate;
    }
    return -1;
}

bool releaseDrag(int virtualFd, DragContact& drag, int restoreSlotValue) {
    if (!drag.active) return true;
    const bool slotOk = writeEvent(virtualFd, EV_ABS, ABS_MT_SLOT, drag.slot);
    const bool trackingOk = writeEvent(virtualFd, EV_ABS, ABS_MT_TRACKING_ID, -1);
    const bool restoreOk = writeEvent(virtualFd, EV_ABS, ABS_MT_SLOT, restoreSlotValue);
    const bool syncOk = writeSync(virtualFd);
    drag.active = false;
    drag.slot = -1;
    drag.trackingId = -1;
    drag.triggerSlot = -1;
    return slotOk && trackingOk && restoreOk && syncOk;
}

bool startDrag(int virtualFd, DragContact& drag,
               const std::array<Contact, kMaxSlots>& contacts,
               int syntheticSlot, const TouchInfo& touch, int& trackingCursor,
               int x, int y, const Config& config, int triggerSlot,
               int64_t nowUs, int restoreSlotValue) {
    if (drag.active) return false;
    const int trackingId = chooseTrackingId(contacts, touch.minTracking, touch.maxTracking, trackingCursor);
    if (trackingId < 0) return false;

    drag.active = true;
    drag.slot = syntheticSlot;
    drag.trackingId = trackingId;
    drag.triggerSlot = triggerSlot;
    drag.x = std::clamp(x, touch.minX, touch.maxX);
    drag.y = std::clamp(y, touch.minY, touch.maxY);
    drag.rotation = config.rotation;
    drag.rawXRange = std::max(1, touch.maxX - touch.minX);
    drag.rawYRange = std::max(1, touch.maxY - touch.minY);
    drag.screenH = std::max(1, config.screenH);
    drag.lastMoveUs = nowUs;
    drag.fractionalRaw = 0.0;

    const bool ok =
        writeEvent(virtualFd, EV_ABS, ABS_MT_SLOT, syntheticSlot) &&
        writeEvent(virtualFd, EV_ABS, ABS_MT_TRACKING_ID, trackingId) &&
        writeEvent(virtualFd, EV_ABS, ABS_MT_POSITION_X, static_cast<int32_t>(std::lround(drag.x))) &&
        writeEvent(virtualFd, EV_ABS, ABS_MT_POSITION_Y, static_cast<int32_t>(std::lround(drag.y))) &&
        writeEvent(virtualFd, EV_ABS, ABS_MT_SLOT, restoreSlotValue) && writeSync(virtualFd);
    if (!ok) {
        releaseDrag(virtualFd, drag, restoreSlotValue);
        return false;
    }
    return true;
}

bool advanceDrag(int virtualFd, DragContact& drag, const Config& config,
                 const TouchInfo& touch, int64_t nowUs, int restoreSlotValue) {
    if (!drag.active) return true;
    if (!config.enabled) return releaseDrag(virtualFd, drag, restoreSlotValue);
    if (nowUs - drag.lastMoveUs < kMoveIntervalUs) return true;

    const int64_t elapsedUs = std::max<int64_t>(1, nowUs - drag.lastMoveUs);
    drag.lastMoveUs = nowUs;
    const double pixelsPerSecond = 100.0 + config.strength * 17.0;
    const int activeRange = (drag.rotation % 2) ? drag.rawXRange : drag.rawYRange;
    const double rawPerSecond = pixelsPerSecond * static_cast<double>(activeRange) / drag.screenH;
    const double rawMove = rawPerSecond * static_cast<double>(elapsedUs) / 1000000.0;
    drag.fractionalRaw += rawMove;
    const int delta = static_cast<int>(drag.fractionalRaw);
    drag.fractionalRaw -= delta;
    if (delta <= 0) return true;

    const double oldX = drag.x;
    const double oldY = drag.y;
    switch (drag.rotation) {
        case 1: drag.x += delta; break; // portrait-up mapped to raw +X
        case 2: drag.y += delta; break; // reverse portrait mapped to raw +Y
        case 3: drag.x -= delta; break; // landscape-up mapped to raw -X
        default: drag.y -= delta; break; // portrait-up mapped to raw -Y
    }
    drag.x = std::clamp(drag.x, static_cast<double>(touch.minX), static_cast<double>(touch.maxX));
    drag.y = std::clamp(drag.y, static_cast<double>(touch.minY), static_cast<double>(touch.maxY));
    if (std::abs(drag.x - oldX) < .5 && std::abs(drag.y - oldY) < .5) return true;

    return writeEvent(virtualFd, EV_ABS, ABS_MT_SLOT, drag.slot) &&
        writeEvent(virtualFd, EV_ABS, ABS_MT_POSITION_X, static_cast<int32_t>(std::lround(drag.x))) &&
        writeEvent(virtualFd, EV_ABS, ABS_MT_POSITION_Y, static_cast<int32_t>(std::lround(drag.y))) &&
        writeEvent(virtualFd, EV_ABS, ABS_MT_SLOT, restoreSlotValue) && writeSync(virtualFd);
}

void cleanupEngine(int touchFd, int virtualFd, int notifyFd, int watchFd,
                   DragContact& drag, int restoreSlotValue) {
    if (virtualFd >= 0 && drag.active) releaseDrag(virtualFd, drag, restoreSlotValue);
    if (touchFd >= 0) ioctl(touchFd, EVIOCGRAB, 0);
    if (notifyFd >= 0 && watchFd >= 0) inotify_rm_watch(notifyFd, watchFd);
    if (notifyFd >= 0) close(notifyFd);
    if (virtualFd >= 0) {
        ioctl(virtualFd, UI_DEV_DESTROY);
        close(virtualFd);
    }
    if (touchFd >= 0) close(touchFd);
}

} // namespace

extern "C" JNIEXPORT jint JNICALL
Java_com_gamespace_app_DragNative_nativeRun(JNIEnv* env, jclass, jstring pathJ) {
    const char* rawPath = env->GetStringUTFChars(pathJ, nullptr);
    if (!rawPath) return -1;
    const std::string configPath(rawPath);
    env->ReleaseStringUTFChars(pathJ, rawPath);

    g_stop.store(false);
    setStatus("loading dedicated Drag configuration", 1);
    Config config;
    if (!loadConfig(configPath.c_str(), config) || !config.enabled) {
        setStatus("Konfigurasi Drag tidak valid atau belum ON", -8);
        return -8;
    }

    const TouchInfo touch = findTouch(config.screenW, config.screenH, config.rotation);
    if (touch.fd < 0) {
        setStatus("Drag tidak menemukan touchscreen direct MT-B yang kompatibel", -2);
        return -2;
    }
    const int syntheticSlot = touch.maxSlot + 1;
    const int virtualFd = createVirtualTouch(touch.fd, syntheticSlot);
    if (virtualFd < 0) {
        close(touch.fd);
        setStatus("Drag gagal membuat virtual touchscreen dengan slot tambahan", -3);
        return -3;
    }

    const size_t slash = configPath.find_last_of('/');
    const std::string configDir = slash == std::string::npos ? "." : configPath.substr(0, slash);
    const int notifyFd = inotify_init1(IN_NONBLOCK | IN_CLOEXEC);
    const int watchFd = notifyFd >= 0
        ? inotify_add_watch(notifyFd, configDir.c_str(), IN_CLOSE_WRITE | IN_MOVED_TO | IN_CREATE)
        : -1;

    if (ioctl(touch.fd, EVIOCGRAB, 1) < 0) {
        const int savedErrno = errno;
        DragContact emptyDrag{};
        cleanupEngine(touch.fd, virtualFd, notifyFd, watchFd, emptyDrag, touch.minSlot);
        setStatus(std::string("Drag tidak dapat mengambil alih touchscreen (EVIOCGRAB): ") + std::strerror(savedErrno), -4);
        return -4;
    }

    setStatus("running · dedicated Drag native engine owns touchscreen", 2);
    std::array<Contact, kMaxSlots> contacts{};
    DragContact drag{};
    int activeTriggerSlot = -1;
    int inputCurrentSlotIndex = std::clamp(touch.currentSlot - touch.minSlot, 0, kMaxSlots - 1);
    int forwardedCurrentSlotValue = touch.currentSlot;
    int trackingCursor = touch.maxTracking;
    int terminalCode = 0;
    std::string terminalMessage = "stopped";
    std::array<input_event, kMaxPacketEvents> packet{};
    size_t packetCount = 0;
    int64_t lastReloadUs = 0;

    auto fail = [&](const std::string& message, int code) {
        terminalMessage = message;
        terminalCode = code;
        setStatus(message, code);
    };

    while (!g_stop.load()) {
        if (notifyFd >= 0) {
            char events[512];
            if (read(notifyFd, events, sizeof(events)) > 0) lastReloadUs = 0;
        }
        const int64_t nowUs = monotonicMicros();
        if (lastReloadUs == 0 || nowUs - lastReloadUs >= 250000) {
            Config latest;
            if (loadConfig(configPath.c_str(), latest)) config = latest;
            lastReloadUs = nowUs;
        }

        if (!config.enabled && drag.active) {
            if (!releaseDrag(virtualFd, drag, forwardedCurrentSlotValue)) {
                fail(std::string("Gagal melepas pointer Drag saat fitur dimatikan: ") + std::strerror(errno), -6);
                break;
            }
            activeTriggerSlot = -1;
            setStatus("running · Drag dimatikan; menunggu release kontak asli", 2);
        }

        const bool activeTick = drag.active;
        pollfd descriptor{};
        descriptor.fd = touch.fd;
        descriptor.events = POLLIN;
        const int pollResult = poll(&descriptor, 1, activeTick ? 3 : 24);
        if (pollResult < 0) {
            if (errno == EINTR) continue;
            fail(std::string("Poll touchscreen Drag gagal: ") + std::strerror(errno), -5);
            break;
        }
        if (pollResult > 0 && (descriptor.revents & (POLLERR | POLLHUP | POLLNVAL))) {
            fail("Device touchscreen Drag terputus", -5);
            break;
        }

        if (pollResult > 0 && (descriptor.revents & POLLIN)) {
            while (!g_stop.load()) {
                input_event event{};
                const ssize_t count = read(touch.fd, &event, sizeof(event));
                if (count < 0) {
                    if (errno == EAGAIN || errno == EINTR) break;
                    fail(std::string("Baca event touchscreen Drag gagal: ") + std::strerror(errno), -5);
                    break;
                }
                if (count == 0) break;
                if (count != static_cast<ssize_t>(sizeof(event))) continue;
                if (packetCount >= packet.size()) {
                    fail("Paket sentuhan Drag terlalu besar; input dihentikan dengan aman", -7);
                    break;
                }
                packet[packetCount++] = event;
                if (event.type != EV_SYN || event.code != SYN_REPORT) continue;

                std::array<bool, kMaxSlots> startedThisPacket{};
                std::array<bool, kMaxSlots> pendingAtPacketStart{};
                std::array<bool, kMaxSlots> readyThisPacket{};
                std::array<bool, kMaxSlots> releasedThisPacket{};
                std::array<bool, kMaxSlots> suppressedForPacket{};
                for (int i = 0; i < kMaxSlots; ++i) {
                    pendingAtPacketStart[i] = contacts[i].pending;
                    suppressedForPacket[i] = contacts[i].suppressed;
                }

                const int packetStartSlot = inputCurrentSlotIndex;
                int scanSlot = packetStartSlot;
                for (size_t i = 0; i < packetCount; ++i) {
                    const input_event& current = packet[i];
                    if (current.type != EV_ABS) continue;
                    if (current.code == ABS_MT_SLOT) {
                        scanSlot = std::clamp(current.value - touch.minSlot, 0, kMaxSlots - 1);
                        continue;
                    }
                    Contact& contact = contacts[scanSlot];
                    if (current.code == ABS_MT_TRACKING_ID) {
                        if (current.value < 0) {
                            releasedThisPacket[scanSlot] = true;
                            if (contact.suppressed) suppressedForPacket[scanSlot] = true;
                        } else {
                            contact = Contact{};
                            contact.active = true;
                            contact.pending = true;
                            contact.tracking = current.value;
                            startedThisPacket[scanSlot] = true;
                            pendingAtPacketStart[scanSlot] = true;
                        }
                    } else if (current.code == ABS_MT_POSITION_X && contact.active) {
                        contact.rawX = current.value;
                        contact.pendingHasX = true;
                    } else if (current.code == ABS_MT_POSITION_Y && contact.active) {
                        contact.rawY = current.value;
                        contact.pendingHasY = true;
                    }
                }
                inputCurrentSlotIndex = scanSlot;

                for (int i = 0; i < kMaxSlots; ++i) {
                    Contact& contact = contacts[i];
                    if (contact.active && contact.pending && contact.pendingHasX && contact.pendingHasY) {
                        contact.pending = false;
                        if (pendingAtPacketStart[i] || startedThisPacket[i]) readyThisPacket[i] = true;
                    }
                }

                // The physical contact in the indicator becomes the synthetic Drag contact.
                // Its original coordinates are suppressed, so the game sees one finger moving
                // upward rather than a stationary physical finger plus a second phantom finger.
                bool triggerStartedThisPacket = false;
                if (config.enabled && !drag.active && activeTriggerSlot < 0) {
                    for (int i = 0; i < kMaxSlots; ++i) {
                        Contact& contact = contacts[i];
                        if (!contact.active || contact.pending || contact.suppressed || releasedThisPacket[i]) continue;
                        if (!inDragZone(config, contact.rawX, contact.rawY, touch)) continue;
                        contact.suppressed = true;
                        suppressedForPacket[i] = true;
                        activeTriggerSlot = i;
                        triggerStartedThisPacket = true;
                        break;
                    }
                }

                // Forward every physical event except the trigger contact and split DOWN events
                // that have not yet supplied both axes. The original selected slot is still
                // tracked exactly, including when the stream omits repeated ABS_MT_SLOT events.
                scanSlot = packetStartSlot;
                for (size_t i = 0; i < packetCount; ++i) {
                    const input_event& outgoing = packet[i];
                    if (outgoing.type == EV_ABS && outgoing.code == ABS_MT_SLOT) {
                        scanSlot = std::clamp(outgoing.value - touch.minSlot, 0, kMaxSlots - 1);
                        forwardedCurrentSlotValue = outgoing.value;
                        if (!forwardEvent(virtualFd, outgoing)) {
                            fail(std::string("Forward ABS_MT_SLOT Drag gagal: ") + std::strerror(errno), -6);
                            break;
                        }
                        continue;
                    }

                    const bool triggerSuppressed = suppressedForPacket[scanSlot] || contacts[scanSlot].suppressed;
                    const bool initialBuffered = (startedThisPacket[scanSlot] || pendingAtPacketStart[scanSlot]) &&
                        (readyThisPacket[scanSlot] || contacts[scanSlot].pending || startedThisPacket[scanSlot]);
                    const bool mtContactAxis = outgoing.type == EV_ABS &&
                        (outgoing.code == ABS_MT_TRACKING_ID || outgoing.code == ABS_MT_POSITION_X ||
                         outgoing.code == ABS_MT_POSITION_Y ||
                         (outgoing.code >= ABS_MT_TOUCH_MAJOR && outgoing.code <= ABS_MT_TOOL_Y));
                    if ((triggerSuppressed || initialBuffered) && mtContactAxis) continue;
                    if (!forwardEvent(virtualFd, outgoing)) {
                        fail(std::string("Forward event touchscreen Drag gagal: ") + std::strerror(errno), -6);
                        break;
                    }
                }
                if (terminalCode != 0) break;

                // Delayed DOWN support: some digitizers split tracking ID and X/Y across SYNs.
                // Normal fingers are emitted once both axes are known; the trigger stays hidden.
                for (int i = 0; i < kMaxSlots; ++i) {
                    if (!readyThisPacket[i] || contacts[i].suppressed || releasedThisPacket[i]) continue;
                    const Contact& contact = contacts[i];
                    const int slotValue = i + touch.minSlot;
                    const bool ok = writeEvent(virtualFd, EV_ABS, ABS_MT_SLOT, slotValue) &&
                        writeEvent(virtualFd, EV_ABS, ABS_MT_TRACKING_ID, contact.tracking) &&
                        writeEvent(virtualFd, EV_ABS, ABS_MT_POSITION_X, contact.rawX) &&
                        writeEvent(virtualFd, EV_ABS, ABS_MT_POSITION_Y, contact.rawY) &&
                        writeEvent(virtualFd, EV_ABS, ABS_MT_SLOT, forwardedCurrentSlotValue) && writeSync(virtualFd);
                    if (!ok) {
                        fail(std::string("Meneruskan sentuhan awal Drag gagal: ") + std::strerror(errno), -6);
                        break;
                    }
                }
                if (terminalCode != 0) break;

                if (triggerStartedThisPacket && activeTriggerSlot >= 0) {
                    const Contact& trigger = contacts[activeTriggerSlot];
                    if (!startDrag(virtualFd, drag, contacts, syntheticSlot, touch, trackingCursor,
                            trigger.rawX, trigger.rawY, config, activeTriggerSlot,
                            monotonicMicros(), forwardedCurrentSlotValue)) {
                        fail("Pointer Drag native gagal dibuat; tidak ada kontak yang dibiarkan menggantung", -9);
                        break;
                    }
                    setStatus("running · trigger terdeteksi · satu pointer sedang diseret ke atas", 2);
                }

                if (activeTriggerSlot >= 0 && releasedThisPacket[activeTriggerSlot]) {
                    if (!releaseDrag(virtualFd, drag, forwardedCurrentSlotValue)) {
                        fail(std::string("Release Drag saat jari diangkat gagal: ") + std::strerror(errno), -6);
                        break;
                    }
                    contacts[activeTriggerSlot] = Contact{};
                    activeTriggerSlot = -1;
                    setStatus("running · Drag siap untuk sentuhan berikutnya", 2);
                }

                for (int i = 0; i < kMaxSlots; ++i) {
                    if (!releasedThisPacket[i]) continue;
                    if (i == activeTriggerSlot) continue;
                    contacts[i] = Contact{};
                }
                packetCount = 0;
            }
        }

        if (terminalCode != 0) break;
        if (drag.active) {
            Config latest;
            if (loadConfig(configPath.c_str(), latest)) config = latest;
            if (!advanceDrag(virtualFd, drag, config, touch, monotonicMicros(), forwardedCurrentSlotValue)) {
                fail(std::string("Pembaruan posisi Drag gagal: ") + std::strerror(errno), -6);
                break;
            }
        }
    }

    if (terminalCode == 0 && g_stop.load()) {
        terminalMessage = "stopped";
        terminalCode = 0;
    }
    cleanupEngine(touch.fd, virtualFd, notifyFd, watchFd, drag, forwardedCurrentSlotValue);
    if (terminalCode < 0) setStatus(terminalMessage, terminalCode);
    else setStatus("stopped · dedicated Drag engine released touchscreen", 0);
    return terminalCode;
}

extern "C" JNIEXPORT void JNICALL
Java_com_gamespace_app_DragNative_nativeStop(JNIEnv*, jclass) {
    g_stop.store(true);
    setStatus("stopping · melepas touchscreen", 3);
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_gamespace_app_DragNative_nativeStatus(JNIEnv* env, jclass) {
    std::string value;
    {
        std::lock_guard<std::mutex> guard(g_status_mutex);
        value = g_status_text;
    }
    return env->NewStringUTF(value.c_str());
}

extern "C" JNIEXPORT jint JNICALL
Java_com_gamespace_app_DragNative_nativeStatusCode(JNIEnv*, jclass) {
    return g_status.load();
}

extern "C" JNIEXPORT void JNICALL
Java_com_gamespace_app_DragNative_nativePrepare(JNIEnv*, jclass) {
    g_stop.store(false);
    setStatus("idle", 0);
}
