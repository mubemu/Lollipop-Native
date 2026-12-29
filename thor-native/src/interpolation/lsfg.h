#pragma once
#include <stdbool.h>
#include <stdint.h>
#include <vulkan/vulkan_core.h>
#ifdef __cplusplus
extern "C" {
#endif
typedef struct thor_lsfg thor_lsfg;
// Borrowed, serialized Vulkan 1.2+ context. See README.md for required enabled
// features, image usage, queue synchronization and private resource location.
typedef struct thor_lsfg_config {
    VkInstance instance;
    VkPhysicalDevice physical;
    VkDevice device;
    VkQueue queue;
    uint32_t family;
    PFN_vkGetInstanceProcAddr get_proc;
    VkSwapchainKHR swapchain;
    VkExtent2D extent;
    const VkImage* images;
    uint32_t count;
    const char* dll_path;
    bool fp16;
} thor_lsfg_config;
thor_lsfg* thor_lsfg_create(const thor_lsfg_config*);
void thor_lsfg_destroy(thor_lsfg*);
void thor_lsfg_reset(thor_lsfg*);
// false means no wait was consumed. Only then may the caller present normally.
// generated counts accepted interpolated presents, including on restore error.
bool thor_lsfg_present(thor_lsfg*, VkQueue, const VkPresentInfoKHR*,
                       uint64_t interval_ns, uint32_t* generated, VkResult* result);
#ifdef __cplusplus
}
#endif
