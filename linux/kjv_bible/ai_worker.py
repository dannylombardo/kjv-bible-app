"""Runs the language model for assistant.py. Reads one JSON request per line, writes JSON events.

Usage: python3 -m kjv_bible.ai_worker MODEL [cpu|gpu]"""

import json
import os
import re
import sys
import traceback


def main():
    # The native library prints to stdout; keep the real one for events and send its chatter to stderr.
    out = os.fdopen(os.dup(1), "w", encoding="utf-8")
    os.dup2(2, 1)

    def emit(**event):
        out.write(json.dumps(event) + "\n")
        out.flush()

    path, want = sys.argv[1], (sys.argv[2:] or ["cpu"])[0]
    engine = None
    for line in sys.stdin:
        try:
            request = json.loads(line)
            import litert_lm as lm

            if engine is None:
                emit(status="Loading the model…")
                cache = os.path.join(os.environ.get("XDG_CACHE_HOME") or os.path.expanduser("~/.cache"), "kjv-bible", "model")
                os.makedirs(cache, exist_ok=True)
                for backend in ([lm.Backend.GPU()] if want == "gpu" else []) + [lm.Backend.CPU()]:
                    try:
                        engine = lm.Engine(path, backend=backend, cache_dir=cache)
                        break
                    except Exception as e:  # the GPU may be missing or too small; the processor always works
                        error = e
                if engine is None:
                    raise error
            emit(status="Reading the verses…")
            history = [{"role": m["role"], "content": [{"type": "text", "text": m["content"]}]} for m in request["history"]]
            with engine.create_conversation(
                    system_message=request["system"], messages=history or None, thinking_config=lm.ThinkingConfig(enable_thinking=False),
                    sampler_config=lm.SamplerConfig(top_k=40, top_p=0.9, temperature=0.4), max_output_tokens=700) as chat:
                text = ""
                for piece in chat.send_message_stream(request["prompt"]):
                    text += piece_text(piece)
                    emit(text=clean(text))
            emit(done=True)
        except ImportError:
            emit(error="This build does not include the assistant’s engine.")
        except Exception as e:
            traceback.print_exc()
            emit(error=str(e) or type(e).__name__)


def piece_text(piece):
    content = piece.get("content") if hasattr(piece, "get") else getattr(piece, "content", None)
    if isinstance(content, str):
        return content
    return "".join((c.get("text") if hasattr(c, "get") else getattr(c, "text", "")) or "" for c in content or [])


def clean(text):
    return re.sub(r"<think>[\s\S]*?(</think>|$)", "", text).replace("</think>", "").lstrip()


if __name__ == "__main__":
    main()
