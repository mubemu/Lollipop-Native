// SPDX-License-Identifier: GPL-3.0-or-later
#pragma once

// Included once by the guarded LSFG bridge. All Vulkan objects are borrowed
// from the same compute/present queue or owned by this swapchain's runtime.
#include <array>
#include <atomic>
#include <bitset>
#include <cstdint>
#include <cstdlib>
#include "lsfg-vk-common/vulkan/command_buffer.hpp"
#include "lsfg-vk-common/vulkan/vulkan.hpp"

namespace thor_repair {
// The adapter admits one runtime. A UI update touches only this word.
// Keep a successful request when switching optical flow recreates the runtime.
constexpr uint32_t Ready=1, Enabled=2, Failed=4, Requested=8, Wanted=16;
static std::atomic<uint32_t> mode{0};
static constexpr uint32_t estimate[]={
#include "thor_estimate.inc"
};
static constexpr uint32_t repair[]={
#include "thor_repair.inc"
};

class Pass {
    const vk::Vulkan* vk_{};
    VkDevice device_{};
    VkExtent2D extent_{};
    VkImage input_[3]{};
    VkImage output_{};
    VkDeviceMemory pixels_{}, tiles_{};
    VkBuffer buffer_{};
    VkImageView view_[4]{};
    VkDescriptorSetLayout layout_{};
    VkPipelineLayout pipelineLayout_{};
    VkDescriptorPool pool_{};
    VkDescriptorSet set_[2]{};
    VkPipeline first_{}, last_{};
    uint32_t groupsX_{},groupsY_{};
    bool opted_{};
    static constexpr auto format=VK_FORMAT_R8G8B8A8_UNORM;
    static constexpr VkImageUsageFlags usage=VK_IMAGE_USAGE_STORAGE_BIT | VK_IMAGE_USAGE_TRANSFER_SRC_BIT;
    static constexpr VkImageSubresourceRange color{VK_IMAGE_ASPECT_COLOR_BIT,0,1,0,1};
    static constexpr auto compute=VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT;
    static constexpr auto transfer=VK_PIPELINE_STAGE_TRANSFER_BIT;

    void release() noexcept {
        if (!vk_) return;
        const auto& d=vk_->df();
        if (last_) d.DestroyPipeline(device_,last_,nullptr);
        if (first_) d.DestroyPipeline(device_,first_,nullptr);
        if (pool_) d.DestroyDescriptorPool(device_,pool_,nullptr);
        if (pipelineLayout_) d.DestroyPipelineLayout(device_,pipelineLayout_,nullptr);
        if (layout_) d.DestroyDescriptorSetLayout(device_,layout_,nullptr);
        for(auto h:view_) if(h) d.DestroyImageView(device_,h,nullptr);
        if (output_) d.DestroyImage(device_,output_,nullptr);
        if (buffer_) d.DestroyBuffer(device_,buffer_,nullptr);
        if (pixels_) d.FreeMemory(device_,pixels_,nullptr);
        if (tiles_) d.FreeMemory(device_,tiles_,nullptr);
        vk_=nullptr;
    }
    bool memory(VkMemoryRequirements req,VkDeviceMemory& out,VkImage image,VkBuffer buffer) {
        const auto type=vk_->findMemoryTypeIndex(std::bitset<32>(req.memoryTypeBits),false);
        if(!type) return false;
        // Each allocation belongs to just this resource. Include the hints
        // even on devices requiring dedicated optimal image memory.
        VkMemoryDedicatedAllocateInfo dedicated{VK_STRUCTURE_TYPE_MEMORY_DEDICATED_ALLOCATE_INFO};
        dedicated.image=image;
        dedicated.buffer=buffer;
        VkMemoryAllocateInfo a{VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO};
        a.pNext=&dedicated;
        a.allocationSize=req.size;
        a.memoryTypeIndex=*type;
        VkDeviceMemory m{};
        if (vk_->df().AllocateMemory(device_,&a,nullptr,&m)!=VK_SUCCESS) return false;
        out=m;
        return true;
    }
    size_t cacheBytes() const noexcept {
        size_t size=0;
        const auto query=vk_->df().GetPipelineCacheData;
        if (!query || !vk_->cache() ||
            query(device_,vk_->cache(),&size,nullptr)!=VK_SUCCESS) return 0;
        return size;
    }
    template<size_t N> bool pipeline(const uint32_t (&words)[N],VkPipeline& out) {
        const auto& d=vk_->df();
        VkShaderModuleCreateInfo mod{VK_STRUCTURE_TYPE_SHADER_MODULE_CREATE_INFO};
        mod.codeSize=sizeof(words);
        mod.pCode=words;
        VkShaderModule m{};
        if (d.CreateShaderModule(device_,&mod,nullptr,&m)!=VK_SUCCESS) return false;
        VkComputePipelineCreateInfo p{VK_STRUCTURE_TYPE_COMPUTE_PIPELINE_CREATE_INFO};
        p.stage.sType=VK_STRUCTURE_TYPE_PIPELINE_SHADER_STAGE_CREATE_INFO;
        p.stage.stage=VK_SHADER_STAGE_COMPUTE_BIT;
        p.stage.module=m;
        p.stage.pName="main";
        p.layout=pipelineLayout_;
        const auto status=d.CreateComputePipelines(device_,vk_->cache(),1,&p,nullptr,&out);
        d.DestroyShaderModule(device_,m,nullptr);
        return status==VK_SUCCESS && out;
    }
    bool create(const LsfgNxCreateInfo& info) {
        if (!((extent_.width==1280 && extent_.height==720) ||
              (extent_.width==960 && extent_.height==540))) return false;
        if (!input_[0] || !input_[1] || !input_[2] || input_[0]==input_[1] ||
            input_[1]==input_[2] || input_[0]==input_[2]) return false;
        auto properties=reinterpret_cast<PFN_vkGetPhysicalDeviceImageFormatProperties>(
            info.get_instance_proc_addr(info.instance,"vkGetPhysicalDeviceImageFormatProperties"));
        VkImageFormatProperties support{};
        if (!properties || properties(info.physical_device,format,VK_IMAGE_TYPE_2D,
            VK_IMAGE_TILING_OPTIMAL,usage,0,&support)!=VK_SUCCESS ||
            support.maxExtent.width<extent_.width || support.maxExtent.height<extent_.height ||
            !(support.sampleCounts&VK_SAMPLE_COUNT_1_BIT)) return false;
        const auto& d=vk_->df();
        groupsX_=(extent_.width+31)/32;
        groupsY_=(extent_.height+15)/16;
        const VkDeviceSize bytes=VkDeviceSize(groupsX_)*groupsY_*16;
        VkImageCreateInfo image{VK_STRUCTURE_TYPE_IMAGE_CREATE_INFO};
        image.imageType=VK_IMAGE_TYPE_2D;
        image.format=format;
        image.extent={extent_.width,extent_.height,1};
        image.mipLevels=image.arrayLayers=1;
        image.samples=VK_SAMPLE_COUNT_1_BIT;
        image.tiling=VK_IMAGE_TILING_OPTIMAL;
        image.usage=usage;
        image.sharingMode=VK_SHARING_MODE_EXCLUSIVE;
        VkImage created{};
        if (d.CreateImage(device_,&image,nullptr,&created)!=VK_SUCCESS) return false;
        output_=created;
        VkMemoryRequirements req{};
        d.GetImageMemoryRequirements(device_,output_,&req);
        if (!memory(req,pixels_,output_,VK_NULL_HANDLE) ||
            d.BindImageMemory(device_,output_,pixels_,0)!=VK_SUCCESS) return false;
        VkBufferCreateInfo b{VK_STRUCTURE_TYPE_BUFFER_CREATE_INFO};
        b.size=bytes;
        b.usage=VK_BUFFER_USAGE_STORAGE_BUFFER_BIT;
        b.sharingMode=VK_SHARING_MODE_EXCLUSIVE;
        VkBuffer buf{};
        if (d.CreateBuffer(device_,&b,nullptr,&buf)!=VK_SUCCESS) return false;
        buffer_=buf;
        d.GetBufferMemoryRequirements(device_,buffer_,&req);
        if (!memory(req,tiles_,VK_NULL_HANDLE,buffer_) ||
            d.BindBufferMemory(device_,buffer_,tiles_,0)!=VK_SUCCESS) return false;

        VkDescriptorSetLayoutBinding bindings[5]{};
        for (uint32_t i=0;i<4;++i) {
            VkImageViewCreateInfo v{VK_STRUCTURE_TYPE_IMAGE_VIEW_CREATE_INFO};
            v.image=i==3?output_:input_[i];
            v.viewType=VK_IMAGE_VIEW_TYPE_2D;
            v.format=format;
            v.subresourceRange=color;
            VkImageView h{};
            if (d.CreateImageView(device_,&v,nullptr,&h)!=VK_SUCCESS) return false;
            view_[i]=h;
            bindings[i]={i,VK_DESCRIPTOR_TYPE_STORAGE_IMAGE,1,VK_SHADER_STAGE_COMPUTE_BIT,nullptr};
        }
        bindings[4]={4,VK_DESCRIPTOR_TYPE_STORAGE_BUFFER,1,VK_SHADER_STAGE_COMPUTE_BIT,nullptr};
        VkDescriptorSetLayoutCreateInfo l{VK_STRUCTURE_TYPE_DESCRIPTOR_SET_LAYOUT_CREATE_INFO};
        l.bindingCount=5;
        l.pBindings=bindings;
        VkDescriptorSetLayout sl{};
        if (d.CreateDescriptorSetLayout(device_,&l,nullptr,&sl)!=VK_SUCCESS) return false;
        layout_=sl;
        VkPipelineLayoutCreateInfo pl{VK_STRUCTURE_TYPE_PIPELINE_LAYOUT_CREATE_INFO};
        pl.setLayoutCount=1;
        pl.pSetLayouts=&layout_;
        VkPipelineLayout h{};
        if (d.CreatePipelineLayout(device_,&pl,nullptr,&h)!=VK_SUCCESS) return false;
        pipelineLayout_=h;
        const auto before=cacheBytes();
        if (!pipeline(estimate,first_) || !pipeline(repair,last_)) return false;
        VkDescriptorPoolSize sizes[]={{VK_DESCRIPTOR_TYPE_STORAGE_IMAGE,8},
                                      {VK_DESCRIPTOR_TYPE_STORAGE_BUFFER,2}};
        VkDescriptorPoolCreateInfo pool{VK_STRUCTURE_TYPE_DESCRIPTOR_POOL_CREATE_INFO};
        pool.maxSets=2;
        pool.poolSizeCount=2;
        pool.pPoolSizes=sizes;
        VkDescriptorPool desc{};
        if (d.CreateDescriptorPool(device_,&pool,nullptr,&desc)!=VK_SUCCESS) return false;
        pool_=desc;
        // The input roles swap on every captured frame. Keep both sets immutable.
        const VkDescriptorSetLayout layouts[]={layout_,layout_};
        VkDescriptorSetAllocateInfo alloc{VK_STRUCTURE_TYPE_DESCRIPTOR_SET_ALLOCATE_INFO};
        alloc.descriptorPool=pool_;
        alloc.descriptorSetCount=2;
        alloc.pSetLayouts=layouts;
        if (d.AllocateDescriptorSets(device_,&alloc,set_)!=VK_SUCCESS) return false;
        for (uint32_t current=0;current<2;++current) {
            VkDescriptorImageInfo imgs[4]{};
            VkDescriptorBufferInfo bi{buffer_,0,bytes};
            VkWriteDescriptorSet writes[5]{};
            for (uint32_t i=0;i<5;++i) {
                auto& write=writes[i];
                write.sType=VK_STRUCTURE_TYPE_WRITE_DESCRIPTOR_SET;
                write.dstSet=set_[current];
                write.dstBinding=i;
                write.descriptorCount=1;
                write.descriptorType=bindings[i].descriptorType;
                if (i==4) write.pBufferInfo=&bi;
                else {
                    const auto index=i==0?(current^1u):(i==1?current:i);
                    imgs[i]={VK_NULL_HANDLE,view_[index],VK_IMAGE_LAYOUT_GENERAL};
                    write.pImageInfo=&imgs[i];
                }
            }
            d.UpdateDescriptorSets(device_,5,writes,0,nullptr);
        }
        // openLocalContext saved the base pipelines before this pass existed.
        // Do not rewrite that guarded cache on an unchanged warm open.
        const auto after=cacheBytes();
        if (after && after!=before) vk_->persistPipelineCache();
        return true;
    }
public:
    Pass()=default;
    Pass(const Pass&)=delete;
    Pass& operator=(const Pass&)=delete;
    ~Pass() {
        // LsfgNxRuntime has already waited for the borrowed device.
        if (opted_) mode.fetch_and(Requested|Wanted,std::memory_order_acq_rel);
        release();
    }
    void prepare(const vk::Vulkan& vk,const LsfgNxCreateInfo& info,
                 VkImage a,VkImage b,VkImage generated) noexcept {
        const char* opt=std::getenv("THOR_LSFG_REPAIR");
        if (!opt || (opt[0]!='1' && opt[0]!='2') || opt[1]) return;
        opted_=true;
        vk_=&vk;
        device_=vk.dev();
        extent_=info.extent;
        input_[0]=a;input_[1]=b;input_[2]=generated;
        bool ok=false;
        try { ok=create(info); } catch (...) { ok=false; }
        if (!ok) release();
        const auto saved=mode.load(std::memory_order_acquire)&(Requested|Wanted);
        const bool enable=(saved&Requested)?bool(saved&Wanted):opt[0]=='2';
        mode.store(saved|(ok?Ready|(enable?Enabled:0u):Failed),std::memory_order_release);
        __android_log_print(ANDROID_LOG_INFO,"ThorRepair",
            "ready=%d enabled=%d extent=%ux%u",int(ok),int(ok&&enable),extent_.width,extent_.height);
    }
    VkImage output(const vk::CommandBuffer& cmd,size_t current,VkImage raw) const noexcept {
        if (!vk_ || current>1 || raw!=input_[2] ||
            !(mode.load(std::memory_order_acquire)&Enabled)) return raw;
        const auto& d=vk_->df();
        const auto cb=cmd.thorBorrowedHandle();
        // Reads of both originals include the capture copy. LSFG's midpoint
        // is retained untouched. An earlier submission can still be copying
        // this scratch output or consuming its tiles on the same queue.
        VkImageMemoryBarrier pre[4]{};
        for (uint32_t i=0;i<4;++i) {
            auto& m=pre[i];
            m.sType=VK_STRUCTURE_TYPE_IMAGE_MEMORY_BARRIER;
            m.srcQueueFamilyIndex=m.dstQueueFamilyIndex=VK_QUEUE_FAMILY_IGNORED;
            m.image=i==3?output_:input_[i];
            m.subresourceRange=color;
            m.srcAccessMask=i<2?VK_ACCESS_TRANSFER_WRITE_BIT:i==2?VK_ACCESS_SHADER_WRITE_BIT:0;
            m.dstAccessMask=i<3?VK_ACCESS_SHADER_READ_BIT:VK_ACCESS_SHADER_WRITE_BIT;
            m.oldLayout=i==3?VK_IMAGE_LAYOUT_UNDEFINED:VK_IMAGE_LAYOUT_GENERAL;
            m.newLayout=VK_IMAGE_LAYOUT_GENERAL;
        }
        d.CmdPipelineBarrier(cb,transfer|compute,compute,0,0,nullptr,0,nullptr,4,pre);
        d.CmdBindPipeline(cb,VK_PIPELINE_BIND_POINT_COMPUTE,first_);
        d.CmdBindDescriptorSets(cb,VK_PIPELINE_BIND_POINT_COMPUTE,pipelineLayout_,0,1,&set_[current],0,nullptr);
        d.CmdDispatch(cb,groupsX_,groupsY_,1);
        VkBufferMemoryBarrier visible{VK_STRUCTURE_TYPE_BUFFER_MEMORY_BARRIER};
        visible.srcAccessMask=VK_ACCESS_SHADER_WRITE_BIT;
        visible.dstAccessMask=VK_ACCESS_SHADER_READ_BIT;
        visible.srcQueueFamilyIndex=visible.dstQueueFamilyIndex=VK_QUEUE_FAMILY_IGNORED;
        visible.buffer=buffer_;
        visible.size=VK_WHOLE_SIZE;
        d.CmdPipelineBarrier(cb,compute,compute,0,0,nullptr,1,&visible,0,nullptr);
        d.CmdBindPipeline(cb,VK_PIPELINE_BIND_POINT_COMPUTE,last_);
        d.CmdDispatch(cb,(extent_.width+7)/8,(extent_.height+7)/8,1);
        // recordOutput immediately serializes shader writes to transfer reads
        // and restores GENERAL. Order the next LSFG write even if disabled.
        d.CmdPipelineBarrier(cb,compute,compute,0,0,nullptr,0,nullptr,0,nullptr);
        return output_;
    }
};
} // namespace thor_repair

extern "C" uint32_t thor_lsfg_repair_set(uint32_t enable) {
    using namespace thor_repair;
    if (enable>1) return 0;
    uint32_t expected=mode.load(std::memory_order_acquire);
    const uint32_t desired=Ready|Requested|(enable?Enabled|Wanted:0u);
    while (expected&Ready) {
        if (mode.compare_exchange_weak(expected,desired,std::memory_order_acq_rel)) return 1;
    }
    return 0;
}
extern "C" uint32_t thor_lsfg_repair_get(void) {
    return thor_repair::mode.load(std::memory_order_acquire)&7u;
}
