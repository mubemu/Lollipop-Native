#include "pace.h"
#include "thor_pair_probe.h"

namespace thor_pair_probe {
extern "C" Capture* thor_pair_probe_swap(Capture* value) noexcept {
    auto* old=current;
    current=value;
    return old;
}
} // namespace thor_pair_probe

extern "C" bool thor_lsfg_present_timed(thor_lsfg* ctx, VkQueue queue,
                                         const VkPresentInfoKHR* present,
                                         uint64_t interval_ns, uint32_t* generated,
                                         VkResult* result, thor_lsfg_queue_gate gate,
                                         void* user, bool timed) {
    return thor_lsfg_present_tuned(ctx,queue,present,interval_ns,generated,result,gate,user,timed,3);
}

extern "C" bool thor_lsfg_present_tuned(thor_lsfg* ctx, VkQueue queue,
                                         const VkPresentInfoKHR* present,
                                         uint64_t interval_ns, uint32_t* generated,
                                         VkResult* result, thor_lsfg_queue_gate gate,
                                         void* user, bool timed, uint32_t lead) {
    using namespace thor_lsfg_pace;
    if (interval_ns && !gate) {
        if (generated) *generated = 0;
        thor_lsfg_reset(ctx);
        return false;
    }
    struct Restore {
        Gate old;
        ~Restore() { active = old; }
    } state{active};
    active = {gate, user, timed, lead>=1 && lead<=3 ? lead : 3u};
    return thor_lsfg_present(ctx, queue, present, interval_ns, generated, result);
}

extern "C" bool thor_lsfg_present_paced(thor_lsfg* ctx, VkQueue queue,
                                         const VkPresentInfoKHR* present,
                                         uint64_t interval_ns, uint32_t* generated,
                                         VkResult* result, thor_lsfg_queue_gate gate,
                                         void* user) {
    return thor_lsfg_present_timed(ctx,queue,present,interval_ns,generated,result,gate,user,false);
}
