#!/usr/bin/env bash
# Dev-time step (not part of the app/F-Droid build): convert the models we ship to ORT format and
# derive the reduced-ops config that the minimal ORT build compiles in.
# Uses the host ORT python package of the SAME version as the runtime (1.28.0) so the .ort files load.
set -euo pipefail
ROOT=$(cd "$(dirname "$0")/.." && pwd)
PY=${PY:-$ROOT/.venv-tools/bin/python}
IN=${1:-$ROOT/models/onnx}; OUT=$ROOT/models/ort
rm -rf "$OUT"; mkdir -p "$OUT"; cp "$IN"/*.onnx "$OUT"/
"$PY" -m onnxruntime.tools.convert_onnx_models_to_ort "$OUT" \
   --optimization_style Fixed --enable_type_reduction --target_platform arm \
   --output_dir "$OUT"
rm -f "$OUT"/*.onnx
cp "$OUT"/required_operators_and_types.config "$ROOT/config/required_operators_and_types.config"
echo "config -> config/required_operators_and_types.config"
