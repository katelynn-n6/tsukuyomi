#!/usr/bin/env bash
# Quality/latency shootout between Workers AI models for /explain.
# WARNING: every call bills the account's daily neuron allocation.
# Run only after the 00:00 UTC reset (7pm EST) and only with intent.
URL="https://tsukuyomi-explain.katelynnnguyen6.workers.dev/explain"
MODELS=(
  "@cf/qwen/qwen3.8-27b"
  "@cf/openai/gpt-oss-20b"
  "@cf/google/gemma-4-26b-a4b-it"
  "@cf/mistral/mistral-small-3.1-24b-instruct"
)
# Battery: an ambiguous line, a conjugation-heavy line, a plain line.
line1='{"sentence":"このジェダイトにとっておきの策があります","context":"{\"premise\":\"villains stealing energy\",\"characters\":[{\"name\":\"Jadeite\",\"note\":\"pompous self-reference\"}]}","previous":"ふっ、私こそがジェダイトだ","model":"MODEL"}'
line2='{"sentence":"食べさせられてしまったんだよ。","word":"食べさせられて","base":"食べる","reading":"タベサセラレテ","model":"MODEL"}'
line3='{"sentence":"明日は雨が降るかもしれない。","model":"MODEL"}'

for m in "${MODELS[@]}"; do
  echo "=== $m"
  for line in "$line1" "$line2" "$line3"; do
    body=${line/MODEL/$m}
    t0=$(date +%s)
    out=$(curl -s -m 120 -X POST "$URL" -H "Content-Type: application/json" -d "$body")
    t1=$(date +%s)
    echo "--- ${t1}s elapsed"
    echo "$out" | head -c 400
    echo
  done
done
