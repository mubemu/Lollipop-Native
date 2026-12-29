#pragma once

#include <array>
#include <filesystem>
#include <string_view>

namespace candy {
namespace fs = std::filesystem;

struct Paths {
    fs::path game, session, cache;
};

inline bool Contains(const fs::path& base, const fs::path& child) {
    auto a = base.begin(), b = child.begin();
    for (; a != base.end(); ++a, ++b) {
        if (b == child.end() || *a != *b) return false;
    }
    return true;
}

// The Android launcher verifies the signed module and game identity, creates
// a fresh session, and supplies these absolute paths. Fail before the SDK
// falls back to storing profile data under the game root.
inline bool Validate(Paths& paths) {
    std::error_code error;
    std::array<fs::path*, 3> roots{&paths.game, &paths.session, &paths.cache};
    for (auto* root : roots) {
        if (!root->is_absolute()) return false;
        auto canonical = fs::canonical(*root, error);
        if (error || !fs::is_directory(canonical, error) || error) return false;
        *root = std::move(canonical);
    }
    for (auto* first : roots)
        for (auto* second : roots)
            if (first != second && Contains(*first, *second)) return false;
    const auto image = paths.game / "default.xex";
    if (!fs::is_regular_file(image, error) || error) return false;
    auto resolved = fs::canonical(image, error);
    if (error || !Contains(paths.game, resolved)) return false;
    const auto size = fs::file_size(resolved, error);
    return !error && size != 0;
}

struct Flag { const char* key; const char* value; };

// Guest dimensions and presentation preferences are scoped to this process.
// Use one times the original render dimensions and retain scene effects.
inline constexpr Flag display[] = {
    {"video_mode_width", "1280"}, {"video_mode_height", "720"},
    {"video_mode_refresh_rate", "60"}, {"window_width", "1280"},
    {"window_height", "720"}, {"fullscreen", "true"},
    {"host_present_from_non_ui_thread", "true"},
    {"present_render_pass_clear", "false"}, {"thor_refresh_lease", "true"},
    {"fullscreen_exclusive", "false"}, {"allow_game_relative_writes", "false"},
    {"ignore_thread_affinities", "true"}, {"posix_precise_wait_sleep", "true"}
};

// Register these only after loading the graphics plugin. The SDK prepares
// existing shader storage on the launch thread before resuming the title.
inline constexpr Flag graphics[] = {
    {"draw_resolution_scale_x", "1"}, {"draw_resolution_scale_y", "1"},
    {"resolution_scale", "1"}, {"store_shaders", "true"},
    {"vsync", "true"}, {"guest_vblank_pacing", "true"},
    {"occlusion_query_enable", "true"}, {"clear_memory_page_state", "true"},
    {"readback_memexport", "true"}, {"readback_resolve", "none"},
    {"async_shader_compilation", "true"},
    {"async_pipeline_wait", "true"}, {"vulkan_pipeline_creation_threads", "2"},
    // The 1280-wide guest also issues unclipped draws with scissor limits
    // reaching 8192. Their true vertex extent protects the adjacent depth
    // and scene-color planes from lossy EDRAM ownership transfers.
    {"execute_unclipped_draw_vs_on_cpu", "true"},
    {"execute_unclipped_draw_vs_on_cpu_with_scissor", "true"},
    {"thor_pm4", "1"}, {"gpu_bulk_type0", "true"}, {"vulkan_shared_memory_upload_first", "true"},
    {"vulkan_shared_memory_upload_first_subpage", "false"},
    {"vulkan_dynamic_rendering", "false"}, {"direct_host_resolve", "true"},
    {"thor_direct32", "true"}, {"thor_texture64", "true"},
    {"spirv_strict_zero_multiply", "true"},
    {"spirv_allow_contraction_vertex", "false"}, {"spirv_allow_contraction_pixel", "false"},
    {"spirv_relaxed_precision_pixel", "false"},
    {"thor_dynamic_area", "2"}, {"thor_reuse_memexport", "true"},
    {"vulkan_max_frames_in_flight", "2"}, {"spirv_gamma_only_branch", "true"},
    {"spirv_unconditional_unsigned_sample", "true"}, {"spirv_unsigned_texture_variant", "true"},
    {"spirv_implicit_lod_sampling", "true"}, {"spirv_implicit_lod_sampling_1d", "false"}
};
} // namespace candy
