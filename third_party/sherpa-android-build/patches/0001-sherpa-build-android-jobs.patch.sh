# Applied by scripts/build-sherpa.sh to a COPY of the upstream build-android-*.sh (upstream tree untouched):
#  1. make -j4 -> make -j${SHERPA_JOBS:-2}                      (shared box: max 2 jobs)
#  2. pass reproducibility flags into the upstream cmake call     (CFLAGS/LDFLAGS env were NOT picked up: CMakeCache had
#     empty CMAKE_CXX_FLAGS and the .so kept build paths + a GNU build-id)
sed -e 's/^make -j4$/make -j${SHERPA_JOBS:-2}/' \
    -e 's/^\(\s*\)-DANDROID_ABI=/\1-DCMAKE_C_FLAGS="$REPRO_CFLAGS" -DCMAKE_CXX_FLAGS="$REPRO_CFLAGS" -DCMAKE_SHARED_LINKER_FLAGS="$REPRO_LDFLAGS" \\\n\1-DANDROID_ABI=/'
