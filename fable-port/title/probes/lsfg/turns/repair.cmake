# A build-only overlay. All translation units use the same inline accessor,
# while the checked-in LSFG backend and its private manifest remain untouched.
set(turns "${CMAKE_CURRENT_LIST_DIR}")
set(common "${THOR_ROOT}/private/lsfg/pinned/ext/lsfg-vk/lsfg-vk-common/include/lsfg-vk-common/vulkan")
set(cmd_header "${common}/command_buffer.hpp")
file(SHA256 "${cmd_header}" cmd_digest)
if(NOT cmd_digest STREQUAL "8e9fb37f0cf372a3fea76dc25073379983ef8d4cb47d86900ebe8864a77e1bc4")
  message(FATAL_ERROR "Unreviewed command buffer declaration")
endif()
file(READ "${cmd_header}" cmd_source)
string(REPLACE "#include \"../helpers/" "#include \"lsfg-vk-common/helpers/" cmd_source "${cmd_source}")
foreach(name buffer descriptor_set image shader vulkan)
  string(REPLACE "#include \"${name}.hpp\"" "#include \"lsfg-vk-common/vulkan/${name}.hpp\"" cmd_source "${cmd_source}")
endforeach()
string(REPLACE "    private:\n        ls::owned_ptr<VkCommandBuffer> commandBuffer;"
  "        VkCommandBuffer thorBorrowedHandle() const { return *this->commandBuffer; }\n    private:\n        ls::owned_ptr<VkCommandBuffer> commandBuffer;"
  cmd_overlay "${cmd_source}")
if(cmd_overlay STREQUAL cmd_source)
  message(FATAL_ERROR "Missing command buffer handle insertion point")
endif()
set(overlay "${CMAKE_BINARY_DIR}/turns")
file(MAKE_DIRECTORY "${overlay}/lsfg-vk-common/vulkan")
set(staged_header "${overlay}/lsfg-vk-common/vulkan/command_buffer.hpp")
if(EXISTS "${staged_header}")
  file(READ "${staged_header}" staged_source)
endif()
if(NOT staged_source STREQUAL cmd_overlay)
  file(WRITE "${staged_header}" "${cmd_overlay}")
endif()
target_include_directories(thor_lsfg BEFORE PRIVATE "${overlay}" "${turns}")

if(CMAKE_HOST_WIN32)
  set(shader_tools "${CMAKE_ANDROID_NDK}/shader-tools/windows-x86_64")
  set(suffix ".exe")
elseif(CMAKE_HOST_APPLE)
  set(shader_tools "${CMAKE_ANDROID_NDK}/shader-tools/darwin-x86_64")
  set(suffix "")
else()
  set(shader_tools "${CMAKE_ANDROID_NDK}/shader-tools/linux-x86_64")
  set(suffix "")
endif()
set_property(DIRECTORY APPEND PROPERTY CMAKE_CONFIGURE_DEPENDS "${cmd_header}")
foreach(shader estimate repair)
  set(source "${turns}/${shader}.comp")
  set(spv "${overlay}/${shader}.spv")
  set_property(DIRECTORY APPEND PROPERTY CMAKE_CONFIGURE_DEPENDS "${source}")
  execute_process(COMMAND "${shader_tools}/glslc${suffix}" --target-env=vulkan1.1 -O "${source}" -o "${spv}"
    COMMAND_ERROR_IS_FATAL ANY)
  execute_process(COMMAND "${shader_tools}/spirv-val${suffix}" --target-env vulkan1.1 "${spv}"
    COMMAND_ERROR_IS_FATAL ANY)
  file(READ "${spv}" words HEX)
  string(REGEX REPLACE "(..)(..)(..)(..)" "0x\\4\\3\\2\\1u,\n" words "${words}")
  file(WRITE "${overlay}/thor_${shader}.inc" "${words}")
endforeach()

bridge_once("struct LsfgNxRuntime {" "#include \"repair.h\"\n\nstruct LsfgNxRuntime {")
bridge_once("    std::vector<vk::Semaphore> ready;"
  "    std::vector<vk::Semaphore> ready;\n    thor_repair::Pass correction;")
bridge_once("            slots.emplace_back(*vulkan);"
  [=[            slots.emplace_back(*vulkan);
        if(genCapacity==1u)
            correction.prepare(*vulkan,info,backend->sourceImage(*context,0),
                backend->sourceImage(*context,1),backend->destinationImage(*context,0));]=])
bridge_once("recordOutput(slot.frame, backend->destinationImage(*context, 0),"
  [=[auto displayImage=backend->destinationImage(*context,0);
        if(activeCount==1u && historyValid && !historyWarmup &&
           sourceInitialized.at(sourceIndex^1u) && sourceInitialized.at(sourceIndex))
            displayImage=correction.output(slot.frame,sourceIndex,displayImage);
        recordOutput(slot.frame, displayImage,]=])
