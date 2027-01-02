"""Tiiny Remote NAS agent, part: The app's backups.

Not a module of its own: agent.py runs it in its own namespace, after the parts before it, so the names
are shared as when the agent was one file. Run agent.py, not this.
"""
# noqa: F821 (names come from agent.py and the parts before this one)

BACKUP_NAME = re.compile(r"[A-Za-z0-9._-]{1,80}")
BACKUP_MAX = 20 * 1024 ** 3   # 20 GB
BACKUP_KEEP = 5               # per app, the newest


def backup_dir():
    d = os.path.join(DATA, "backups", CTX.app)
    os.makedirs(d, exist_ok=True)
    return d


def backups():
    d = backup_dir()
    out = []
    for n in os.listdir(d):
        if n.endswith(".part"):  # an upload cut off (the agent restarted mid-way): gone after an hour
            try:
                if time.time() - os.stat(os.path.join(d, n)).st_mtime > 3600:
                    os.remove(os.path.join(d, n))
            except OSError:
                pass
        elif n.endswith(".trb"):
            st = os.stat(os.path.join(d, n))
            out.append({"name": n[:-4], "size": st.st_size, "time": int(st.st_mtime)})
    return sorted(out, key=lambda b: b["time"], reverse=True)
