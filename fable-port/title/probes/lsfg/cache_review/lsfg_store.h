// SPDX-License-Identifier: GPL-3.0-or-later
#pragma once

// Only compiled into the optional Android LSFG bridge and its host tests.
// The owner library path, game cache and system defaults remain untouched.
#include <vulkan/vulkan.h>
#include <rex/graphics/vulkan/thor_pipe_store.h>
#include <optional>

namespace thor_lsfg_store {
namespace disk = rex::graphics::vulkan::thor_pipe;
namespace fs = std::filesystem;
constexpr uint32_t kTitle = 0x4746534Cu; // LSFG
constexpr uint32_t kBackend = 0xb2c37b9eu;
constexpr uint32_t kRevision = 1;
struct Target {
    fs::path path;
    disk::Identity id{};
};

// The borrowed device already exposes core Vulkan 1.2. A device outside
// that contract can still use a volatile cache without a disk path.
inline Target Identify(const std::optional<fs::path>& source,
                       PFN_vkGetPhysicalDeviceProperties2 query,
                       VkPhysicalDevice physical, bool half) noexcept {
    try {
        if (!source || source->empty() || !query || !physical) return {};
        VkPhysicalDeviceProperties2 props{};
        props.sType=VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_PROPERTIES_2;
        query(physical,&props);
        if(props.properties.apiVersion<VK_API_VERSION_1_2)return {};
        VkPhysicalDeviceDriverProperties driver{};
        driver.sType=VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_DRIVER_PROPERTIES;
        props.pNext=&driver;
        query(physical,&props);
        const auto& p=props.properties;
        if(!driver.driverID ||
           std::all_of(p.pipelineCacheUUID,p.pipelineCacheUUID+VK_UUID_SIZE,
                       [](uint8_t x){return !x;}))return {};
        Target t;
        t.id={kTitle,p.vendorID,p.deviceID,p.driverVersion,p.apiVersion,
              uint32_t(driver.driverID),kRevision,kBackend,half?16u:32u,{}};
        std::memcpy(t.id.uuid.data(),p.pipelineCacheUUID,VK_UUID_SIZE);
        t.path=*source;
        // Preserve legacy blobs, other drivers and FP32 recovery independently.
        t.path += ".v1.d"+std::to_string(t.id.driver_id)+(half?".f16":".f32");
        return t;
    } catch (...) { return {}; }
}

inline disk::Blob Read(const Target& t) noexcept {
    try {
        disk::Blob blob;
        if(!t.path.empty())disk::ReadBlob(t.path,t.id,blob);
        return blob;
    } catch (...) { return {}; }
}

// Never pass an unverifiable blob to Vulkan. If a driver rejects a verified
// cache, retry once with no data. Device loss is terminal.
inline VkResult Open(const Target& t,VkDevice device,PFN_vkCreatePipelineCache create,
                     VkPipelineCache& out) noexcept {
    out=VK_NULL_HANDLE;
    if(!create)return VK_ERROR_INITIALIZATION_FAILED;
    auto blob=Read(t);
    VkPipelineCacheCreateInfo info{};
    info.sType=VK_STRUCTURE_TYPE_PIPELINE_CACHE_CREATE_INFO;
    info.initialDataSize=blob.length;info.pInitialData=blob.bytes.get();
    auto r=create(device,&info,nullptr,&out);
    if(r!=VK_SUCCESS && r!=VK_ERROR_DEVICE_LOST && blob.length) {
        info.initialDataSize=0;info.pInitialData=nullptr;
        out=VK_NULL_HANDLE;
        r=create(device,&info,nullptr,&out);
    }
    return r;
}

inline bool Save(const Target& t,VkDevice device,VkPipelineCache cache,
                 PFN_vkGetPipelineCacheData query) noexcept {
    if(t.path.empty()||!query||!cache)return false;
    try {
        size_t requested=0;
        if(query(device,cache,&requested,nullptr)!=VK_SUCCESS ||
           requested<=disk::kMinBytes || requested>disk::kMaxBytes)return false;
        auto bytes=std::unique_ptr<uint8_t[]>(new(std::nothrow) uint8_t[requested]);
        if(!bytes)return false;
        auto n=requested;
        if(query(device,cache,&n,bytes.get())!=VK_SUCCESS || n!=requested ||
           !disk::Compatible(t.id,bytes.get(),n))return false;
        std::error_code ec;
        auto status=fs::symlink_status(t.path,ec);
        if((ec && ec!=std::errc::no_such_file_or_directory) ||
           (fs::exists(status) && !fs::is_regular_file(status)))return false;
        // SessionFiles has already created and leased the private parent.
        // The shared publisher writes only the sibling .part before rename.
        return disk::Publish(t.path,t.id,bytes.get(),n,XXH3_64bits(bytes.get(),n));
    } catch (...) { return false; }
}
} // namespace thor_lsfg_store
