"""Asks the study assistant one question without a window: ask.py MODEL_FILE QUESTION"""

import json
import subprocess
import sys
import time

from kjv_bible.assistant import SYSTEM, Assistant
from kjv_bible.bible import Bible


model, question = sys.argv[1], sys.argv[2]
helper = Assistant(Bible(), None)
prompt = helper.prompt(question, helper.ground(question))
print(prompt, "\n")
start, answer = time.time(), ""
proc = subprocess.Popen([sys.executable, "-m", "kjv_bible.ai_worker", model, "cpu"], stdin=subprocess.PIPE, stdout=subprocess.PIPE, text=True)
proc.stdin.write(json.dumps({"system": SYSTEM, "history": [], "prompt": prompt}) + "\n")
proc.stdin.flush()
for line in proc.stdout:
    event = json.loads(line)
    if "text" in event:
        if not answer:
            print(f"first words after {time.time() - start:.0f} s")
        answer = event["text"]
    else:
        print(event)
    if "done" in event or "error" in event:
        break
proc.kill()
print(f"\n{answer}\n\n{time.time() - start:.0f} s")
sys.exit(0 if answer else 1)
