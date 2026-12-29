# Include at the very end of the LSFG CMakeLists.txt, following optional overlays.
if(THOR_LSFG_PAIRED)
  file(READ "${CMAKE_BINARY_DIR}/bridge.cpp" revised)
  bridge_once("thor_lsfg_pace::PairSpacing spacing;" "thor_lsfg_pace::OriginalPhase spacing;")
  bridge_once("thor_lsfg_pace::wait(firstPresent + std::chrono::nanoseconds(intervalNs));"
    "thor_lsfg_pace::wait(spacing.Deadline(firstPresent,intervalNs,activeCount,targets,info));")
  file(WRITE "${CMAKE_BINARY_DIR}/bridge.cpp" "#include \"early.h\"\n${revised}")
endif()
