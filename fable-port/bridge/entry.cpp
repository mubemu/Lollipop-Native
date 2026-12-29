#include <android/log.h>
#include <cerrno>
#include <sched.h>

extern "C" int candy_sdk_main(int argc, char* argv[]);

// Restrict only the current SDL thread. Threads it subsequently creates
// inherit this set. Android's existing allowances always take precedence.
extern "C" __attribute__((visibility("default"))) int SDL_main(int argc, char* argv[]) {
    constexpr auto tag = "CandyBridge";
    cpu_set_t initial{}, selected{}, verified{};
    if (sched_getaffinity(0, sizeof(initial), &initial) != 0) {
        __android_log_print(ANDROID_LOG_ERROR, tag, "Affinity unavailable errno=%d", errno);
        return 1;
    }
    unsigned selected_mask = 0;
    for (int cpu = 0; cpu < 7; ++cpu) {
        if (CPU_ISSET(cpu, &initial)) {
            CPU_SET(cpu, &selected);
            selected_mask |= 1u << cpu;
        }
    }
    if (!selected_mask) {
        __android_log_write(ANDROID_LOG_ERROR, tag, "No permitted processor among CPUs 0-6");
        return 1;
    }
    const bool changed = !CPU_EQUAL(&initial, &selected);
    if (changed && sched_setaffinity(0, sizeof(selected), &selected) != 0) {
        __android_log_print(ANDROID_LOG_ERROR, tag, "Affinity rejected errno=%d", errno);
        return 1;
    }
    int result = 1;
    if (sched_getaffinity(0, sizeof(verified), &verified) == 0 &&
        CPU_EQUAL(&selected, &verified)) {
        result = candy_sdk_main(argc, argv);
    } else {
        __android_log_write(ANDROID_LOG_ERROR, tag, "Affinity changed before launch");
    }
    // Restore only if nothing else has changed this thread's mask.
    if (changed && sched_getaffinity(0, sizeof(verified), &verified) == 0 &&
        CPU_EQUAL(&selected, &verified) &&
        sched_setaffinity(0, sizeof(initial), &initial) != 0) {
        __android_log_print(ANDROID_LOG_WARN, tag, "Affinity restore errno=%d", errno);
    }
    return result;
}
