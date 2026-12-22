# libdovi

Static libraries of libdovi, from [dovi_tool](https://github.com/quietvoid/dovi_tool) (MIT), one per
Android ABI. They are the same files NuvioTV uses. `androidApp/src/main/cpp/CMakeLists.txt` links
them into `libdovi_bridge.so`, which converts Dolby Vision metadata for ExoPlayer.
