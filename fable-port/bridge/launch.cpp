#include "launch_config.h"
#include <android/log.h>
#include <rex/cvar.h>
#include <rex/rex_app.h>
#include <rex/runtime.h>
#include <rex/system/gpu_plugin.h>

#include <memory>
#include <cstdlib>
#include <string>
#include <utility>
#include "generated/default/lollipop_init.h"

namespace {
constexpr auto tag = "CandyBridge";

template <std::size_t N>
bool Apply(const candy::Flag (&flags)[N]) {
    for (const auto& [key, value] : flags) {
        if (!rex::cvar::SetFlagByName(key, value)) {
            __android_log_print(ANDROID_LOG_ERROR, tag, "Runtime setting rejected %s", key);
            return false;
        }
        const auto actual = rex::cvar::GetFlagByName(key);
        if (actual != value &&
            !(std::string_view(key) == "video_mode_refresh_rate" && actual == "60.000000")) {
            __android_log_print(ANDROID_LOG_ERROR, tag, "Runtime setting mismatch %s", key);
            return false;
        }
    }
    return true;
}

class CandyApp final : public rex::ReXApp {
public:
    static std::unique_ptr<rex::ui::WindowedApp> Create(rex::ui::WindowedAppContext& context) {
        return std::unique_ptr<CandyApp>(new CandyApp(context));
    }

private:
    explicit CandyApp(rex::ui::WindowedAppContext& context)
        : ReXApp(context, "lollipop", PPCImageConfig) {}

    candy::Paths roots_;
    std::unique_ptr<rex::system::IGraphicsSystem> backend_;

    bool SetupEnvironment() override {
        roots_ = {rex::cvar::GetFlagByName("game_data_root"),
                  rex::cvar::GetFlagByName("user_data_root"),
                  rex::cvar::GetFlagByName("cache_root")};
        if (!candy::Validate(roots_)) {
            __android_log_write(ANDROID_LOG_ERROR, tag, "Missing game or invalid session directories");
            return false;
        }
        roots_.cache /= "strict";
        std::error_code ec;
        std::filesystem::create_directories(roots_.cache,ec);
        if (ec || !candy::Validate(roots_)) return false;
        if (!ReXApp::SetupEnvironment() || !Apply(candy::display)) return false;
        return true;
    }

    void OnConfigurePaths(rex::PathConfig& paths) override {
        paths.game_data_root = roots_.game;
        paths.user_data_root = roots_.session;
        paths.cache_root = roots_.cache;
        paths.update_data_root.clear();
        paths.metadata_root.clear();
        paths.config_path = roots_.session / "lollipop.toml";
    }

    bool SetupPresentation() override {
        // Use the package's one SDK instance. Its factory checks the plugin
        // ABI and owns the library for the life of the process.
        backend_ = rex::system::LoadGpuPlugin("xenos", "vulkan");
        if (!backend_) {
            __android_log_write(ANDROID_LOG_ERROR, tag, "Vulkan backend unavailable");
            return false;
        }
        if (!Apply(candy::graphics)) return false;
        // Preserve the original guest 60 Hz timing. Only pace presentation
        // when the user selects 30. A live LSFG pair has its own limiter.
        const char* limit = std::getenv("THOR_FRAME_LIMIT");
        if (!limit || std::string_view(limit) != "60") {
            constexpr candy::Flag paced[] = {{"frame_limit", "30"}};
            if (!Apply(paced)) return false;
        }
        const char* fxaa = std::getenv("THOR_FXAA");
        if (fxaa && std::string_view(fxaa) == "1") {
            constexpr candy::Flag smooth[] = {{"swap_post_effect", "fxaa"}};
            if (!Apply(smooth)) return false;
        }
        return ReXApp::SetupPresentation();
    }

    void OnPreSetup(rex::RuntimeConfig& config) override {
        config.gpu_plugin = "xenos";
        config.graphics = std::move(backend_);
    }


};
} // namespace

REX_DEFINE_APP(lollipop, CandyApp::Create)
