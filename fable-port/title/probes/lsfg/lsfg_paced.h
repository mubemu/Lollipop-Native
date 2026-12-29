#pragma once
#include "lsfg.h"
#ifdef __cplusplus
extern "C" {
#endif
// Percent accepts 50, 75 or 100. The legacy constructor selects 50% Fast.
thor_lsfg* thor_lsfg_create_profile(const thor_lsfg_config*, uint32_t percent, bool quality);
// Only contexts prepared with THOR_LSFG_REPAIR=1 (off) or 2 (on) can
// change while playing. Get returns bits for ready, enabled and failed.
uint32_t thor_lsfg_repair_set(uint32_t enable);
uint32_t thor_lsfg_repair_get(void);
// Hold the same present queue on entry and exit. The callback must not throw.
// false unlocks only that queue, true reacquires it. Other lifecycle locks
// stay held throughout, including the lifetime of user, device and swapchain.
typedef void (*thor_lsfg_queue_gate)(void* user, bool acquire);
bool thor_lsfg_present_paced(thor_lsfg*, VkQueue, const VkPresentInfoKHR*,
                             uint64_t interval_ns, uint32_t* generated, VkResult* result,
                             thor_lsfg_queue_gate gate, void* user);
bool thor_lsfg_present_timed(thor_lsfg*, VkQueue, const VkPresentInfoKHR*,
                             uint64_t interval_ns, uint32_t* generated, VkResult* result,
                             thor_lsfg_queue_gate gate, void* user, bool timed);
bool thor_lsfg_present_tuned(thor_lsfg*, VkQueue, const VkPresentInfoKHR*,
                             uint64_t interval_ns, uint32_t* generated, VkResult* result,
                             thor_lsfg_queue_gate gate, void* user, bool timed, uint32_t lead);
#ifdef __cplusplus
}
#endif
