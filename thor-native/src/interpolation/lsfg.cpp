#include "lsfg.h"

#if THOR_LSFG_BACKEND
#include "lsfg_bridge.h"
#include <atomic>
#include <memory>
#include <string>
#include <sys/stat.h>

struct thor_lsfg {
    LsfgNxRuntime* runtime;
    VkQueue queue;
    VkSwapchainKHR swapchain;
    uint32_t count;
    bool failed;
};

// Upstream publishes a process-wide loader pointer. Never run two instances.
static std::atomic_flag in_use = ATOMIC_FLAG_INIT;
static bool valid(const thor_lsfg_config& c) {
    if (!c.instance || !c.physical || !c.device || !c.queue || !c.get_proc ||
        c.family == VK_QUEUE_FAMILY_IGNORED || !c.swapchain || !c.images ||
        c.count < 2 || c.count > 32 || !c.extent.width || !c.extent.height ||
        !c.dll_path || c.dll_path[0] != '/') return false;
    for (uint32_t i = 0; i < c.count; ++i) {
        if (!c.images[i]) return false;
        for (uint32_t j = 0; j < i; ++j) if (c.images[i] == c.images[j]) return false;
    }
    struct stat st{};
    return lstat(c.dll_path, &st) == 0 && S_ISREG(st.st_mode) &&
           st.st_size >= 4096 && st.st_size <= 64 * 1024 * 1024;
}
#endif

extern "C" thor_lsfg* thor_lsfg_create(const thor_lsfg_config* cfg) {
#if THOR_LSFG_BACKEND
    if (!cfg || !valid(*cfg) || in_use.test_and_set()) return nullptr;
    const auto& c = *cfg;
    try {
        if (lsfg_check_dll(c.dll_path, c.fp16)) {
            auto ctx = std::make_unique<thor_lsfg>();
            std::string cache = std::string(c.dll_path) + ".thor2x.cache";
            LsfgNxCreateInfo info{c.instance, c.physical, c.device, c.queue, c.family,
                                 c.get_proc, c.swapchain, c.extent, c.images, c.count,
                                 c.dll_path, cache.c_str(), 1.0f, true, 1u, c.fp16};
            *ctx = {lsfg_nx_create(&info), c.queue, c.swapchain, c.count, false};
            if (ctx->runtime) return ctx.release();
        }
    } catch (...) {}
    in_use.clear();
#else
    (void)cfg;
#endif
    return nullptr;
}

extern "C" void thor_lsfg_destroy(thor_lsfg* ctx) {
#if THOR_LSFG_BACKEND
    if (!ctx) return;
    lsfg_nx_destroy(ctx->runtime);
    delete ctx;
    in_use.clear();
#else
    (void)ctx;
#endif
}

extern "C" void thor_lsfg_reset(thor_lsfg* ctx) {
#if THOR_LSFG_BACKEND
    if (ctx && !ctx->failed) lsfg_nx_reset_history(ctx->runtime);
#else
    (void)ctx;
#endif
}

extern "C" bool thor_lsfg_present(thor_lsfg* ctx, VkQueue queue, const VkPresentInfoKHR* p,
                                   uint64_t interval_ns, uint32_t* generated, VkResult* result) {
    if (generated) *generated = 0;
#if THOR_LSFG_BACKEND
    if (!ctx || ctx->failed) return false;
    if (!generated || !result || !p || queue != ctx->queue ||
        p->sType != VK_STRUCTURE_TYPE_PRESENT_INFO_KHR || p->pNext || p->swapchainCount != 1 ||
        !p->pSwapchains || *p->pSwapchains != ctx->swapchain || !p->pImageIndices ||
        *p->pImageIndices >= ctx->count || !p->waitSemaphoreCount || !p->pWaitSemaphores ||
        (interval_ns > 100000000ULL
#if defined(THOR_MOTION_CAPTURE)
         && interval_ns != 900000000ULL
#endif
        )) {
        thor_lsfg_reset(ctx);
        return false;
    }
    for (uint32_t i = 0; i < p->waitSemaphoreCount; ++i) {
        if (!p->pWaitSemaphores[i]) { thor_lsfg_reset(ctx); return false; }
    }
    const float time = 0.5f;
    VkResult status = VK_ERROR_INITIALIZATION_FAILED;
    if (!lsfg_nx_present(ctx->runtime, queue, p, &time, 1, interval_ns, generated, &status)) {
        thor_lsfg_reset(ctx);
        return false;
    }
    if (status == VK_ERROR_INITIALIZATION_FAILED) status = VK_ERROR_OUT_OF_DATE_KHR;
    ctx->failed = status != VK_SUCCESS && status != VK_SUBOPTIMAL_KHR;
    if (p->pResults) p->pResults[0] = status;
    *result = status;
    return true;
#else
    (void)ctx; (void)queue; (void)p; (void)interval_ns; (void)result;
    return false;
#endif
}
