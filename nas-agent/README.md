# Tiiny Remote NAS agent 2.10.2

Works for Tiiny Remote around the clock, also when your phone is off or away:

- **Automations** you mark "on the NAS", at their time; the results show under **Automate → Results** (and, if you
  like, come to your phone via ntfy: the whole result, or only its name if you choose; runs that read your email or
  calendar push only their name, as anyone who guesses a topic on ntfy.sh can read it; a topic with a login takes an
  access token, agent 2.5.13). Email is read from every account the app sends, up to 5 (agent 2.6).
- **Tests** from the app's **Tests** page (all but the system test), run now or tonight; the app turns what the agent measured
  into results exactly as it does for tests on the phone. With the app's switches (Tests → Test automations) it also runs
  the quick check by itself whenever the Tiiny is free, and the Reference and Quality tests in an empty night shift
  (agent 2.5). Answers to tasks with one right answer are checked by the app, not graded; during a quality test the
  helper and the d3 decision model are unloaded and loaded again afterwards (agent 2.5.1). When the grader is among the
  tested models, the second best grades its answers, so no model grades itself; for an older test that can be done
  afterwards from the answers kept (agent 2.5.9). **Gaps** (a switch in the app): what's out of date or incomplete is
  tested again in an empty night shift. When a NAS test is done, the app's next automatic test waits until its results
  are in the app.
- **The recommended models reviewed** by the Tiiny's AI in the night shift (agent 2.5.11): the app writes the
  questions with your measurements, the agent looks the candidates up on the web (model cards, benchmark sites;
  agent 2.5.14; since 2.6.1 benchmark numbers only: model-card rows, the original's card for a fine-tune, benchmark sites, else "none found"; abliterated/uncensored models left out until 2.9.50; since 2.6.4 the model also looks things up itself mid-round, up to 10 times: searches, pages, model cards), asks them round by round and the app reads the answers.
- **Stuck models** (agent 2.5): an answer that hangs is interrupted before it's tried again; a load that hangs for
  5 minutes unloads one other model and tries again: the first in the room order that takes 10% of the NPU or more
  (2.9.25; the biggest other model before). Its requests carry the app name "Tiiny Remote NAS", so
  the Tiiny's own statistics count them apart.
- **The night shift** (agent 2.0): in the hours set in the app (Settings → Night shift) it works through the night
  queue: tests, and images, edits, videos and songs sent with 🌙 Tonight. It loads the models each job needs (unloading
  only what must make room; the speed test alone has the Tiiny to itself) and puts back the ones that were loaded before.
  When the Tiiny is hot (80 °C or more, agent 2.2), a job waits up to 20 minutes for it to cool below 72 °C, and each
  result notes the hottest reading; in the morning the app brings the results in (made files into the
  Gallery) and a report comes as a notice and under Automate → Results.
- **Load ahead** (Automatic): loads the model you usually use shortly before the hour, into free NPU room only.
- **It doesn't get in your way** (agent 2.2.2): while the phone uses the Tiiny (a chat answer, Create, a translation or
  a reading, a test on the phone) the app asks it to hold its jobs; it also waits while the NPU is busy for something else.
- **The Tiiny's temperatures** (agent 2.1): every 15 seconds while the NPU works (2.9.20; 20 since 2.9.16), once a minute when it idles, shown in the app's status panel, noted with NPU faults and
  with each job (agent 2.2).
- **Backups**, encrypted on the phone before they arrive.

It's Python using only the standard library (`agent.py` and its parts), in a Docker container. One thing at a time on the Tiiny (an
automation waits for a night job and the other way round), on your phone's time zone, which the app sends.

## Set it up (Ugreen NAS, or any Docker host on your home network)

1. Make a secret: `openssl rand -hex 24` (or any 32+ random letters and digits).
2. In Docker (Ugreen: **Docker → Project → Create**), paste [`docker-compose.yml`](docker-compose.yml),
   put your secret in `AGENT_TOKEN` and deploy. (No time zone to set: the app sends your phone's.)
3. In the app: **Automate → Connectors → NAS agent**: address `http://<your NAS's IP>:8765`, the same token,
   **Save**, then **Test**. It should say the Tiiny is reachable.
4. Optional, in the same card: your calendars' **private iCal links** (one field per calendar, up to 10; agent 1.3 or newer
   reads them all, older ones only the first; the NAS can't read the phone's calendar;
   Google Calendar: Settings → your calendar → "Secret address in iCal format") and an **ntfy** topic URL for push.
5. Edit an automation, set **Runs on → The NAS agent**, save. The app sends it to the NAS.

Tiiny Remote and Tiiny Remote Exp can both use the same agent: from version 1.5 on it keeps each app's automations,
connectors and results apart.

### From a terminal instead (SSH from the phone: Termius, Termux…)

The app shows these steps with a Copy button each: **Automate → Connectors → NAS agent → Set up NAS**.

```
mkdir -p ~/tiiny-agent && cd ~/tiiny-agent
TOKEN=$(openssl rand -hex 24); echo $TOKEN     # copy it for the app
curl -fsSL https://raw.githubusercontent.com/JacopoSmo/tiiny-remote/main/nas-agent/docker-compose.yml -o docker-compose.yml
sed -i "s/change-me-to-a-long-random-secret/$TOKEN/" docker-compose.yml
sudo docker compose up -d                       # or: sudo docker-compose up -d
sudo docker logs tiiny-agent                    # "… on port 8765"
hostname -I                                     # the NAS's address for the app
```

The setup file names a fixed version of the image (since 2.9.5), so an update is a choice, never whatever
"latest" is at the time. To update, set the version the app expects (it says which) and start it:
`sed -i 's#tiiny-remote-agent:[A-Za-z0-9.]*$#tiiny-remote-agent:2.10.2#' docker-compose.yml && sudo docker compose pull && sudo docker compose up -d`
(the app's step 5 has the command with the right version). Built on the NAS instead (a `build:` line in the setup
file)? Build it again: `sudo docker compose up -d --build`. Optionally free space by deleting the old images
nothing uses any more: `sudo docker image prune -f`.

What 2.10.2 changes (with app 5.9.4): the calendar knows monthly and yearly repeats (every second month on the 15th, the
last Friday of the month, a birthday), and weekdays only; before, such an event showed on its first date alone. Repeats are
counted in the event's own time zone. A rule the agent can't work out is said under the list. An email with a broken header
no longer ends the whole summary; one that can't be read all the same is counted. An automation or a job waits for a model that is
still loading. One due shortly before midnight still runs when the agent is back within 30 minutes. A load after an unload
waits until the unloaded model has left the Tiiny's list. The log: one broken line no longer costs the whole log, a start
the Tiiny dropped is called that, a silent Tiiny is said with the real time, and job titles and file names stay out of it.

What 2.10.1 changed (with app 5.9.1): a page that repeats certain words many thousand times no longer holds the agent up (the
check for hidden instructions took 13 s for 60 kB, and far longer for more). A web page's `<header>` and `<form>` are read,
as in the app: pages wrapped in one form can come back empty without them. The review's lookups are logged with the
length of what was asked, never its words. The check also knows "don't tell the user" in German. The night's push and the log say "1 job" and "3 jobs",
no longer "job(s)".

What 2.10.0 changed (with app 5.9.0): a Science test's lines in the log begin "Science test:" in the same way. The agent takes these two names and no other.

What 2.9.62 changed (with app 5.8.164): a Truth test's lines in the log begin "Truth test:" and no longer "Quality test:" (the app sends the name with the job; only that one name is taken).

What 2.9.61 changed (with app 5.8.163): a quality job may ask for one try ("one_try", sent by the app's Truth test). When a model's thinking then uses up its room, the try with twice the room is left out and the model is asked once without thinking. Every other job keeps its three tries.

What 2.9.60 changed (with app 5.8.162): every web search writes one line in the log with the length of its query, never its words (as the app's own log since 5.8.159), and an automation's query that is cut to its first 200 characters is said with the length asked for; both to judge the 200-character limit for a query.

What 2.9.59 changed (with app 5.8.157): text a web page or an email hides from its reader (the hidden attribute,
display:none or visibility:hidden on the element itself) is left out before a model reads it. A search query that looks
as if it holds a key, a token or a password isn't sent. A page, a search's results or an email that seems to give a
model instructions is named in the log, a calendar entry too; it still goes along as data only. A finished job's
result names the model that made it.

What 2.9.58 changed (with app 5.8.156): when the model that checks a new Quality set's tasks sends an empty answer (its
thinking used up its room), it is asked once more without thinking, and the log says so. Empty again, the result names
the checker, so the app can say who couldn't check. Until now the tasks went back with no word of a checker.

What 2.9.57 changes (with app 5.8.155): the alerts write percentages without a space ("NPU above 90% for 180 s"), as the
app does everywhere now. Nothing else.

What 2.9.56 changes (with app 5.8.147): the recommendation review and automations with tools keep their tools in every
request. Until now the last request went out without them; a model that still wanted one wrote the call as plain text,
which passed for the answer (the app's issue #12, found by Tiiny support). A call past the limit isn't carried out.

What 2.9.55 changed (with app 5.8.146): the second model that checks a new Quality set's tasks also gets the tasks in use
before (the app sends them as the check's "tail"), since one of those stays when a new task has a fault.

What 2.9.54 changed (with app 5.8.144): a new Quality set's writer is no longer checked by the second model when its
answer holds no list (no "[ … { … ]" in it: none at all, or one cut off; the app asks for this with "needs": "list" in
the job's check). On 28 Dec 2026 a checker
worked twelve minutes on such an answer, and nothing could be kept of it.

What 2.9.53 changes (with app 5.8.139): only words. The app's page "Test" is called "Tests" now, and the agent's notices
that point there ("Tests → System test", "Tiiny Remote → Tests") say so.

What 2.9.52 changes (with app 5.8.130): a test pauses for the Tiiny's daily summary only when the Tiiny says a run has
started and its deadline is still ahead. A model the Tiiny lists as running no longer counts: on 28 Dec that was the
test's own model, and the test paused for a summary nobody wrote.

What 2.9.51 changes (with app 5.8.127): in the Decision test's two extra sets (project search; web and files) the
first question that gets no answer is written to the log with its reason. It counted as wrong without a word.

What 2.9.50 changes (with app 5.8.126): the benchmark lookup before a review's question no longer leaves out models
with "abliterated", "heretic" or "uncensored" in the id; the app offers them to the reviewers now. It knows the benchmarks of
Scientific work (SciCode, ScienceAgentBench, LAB-Bench, ChemBench) and runs five comparison searches a round (four before).

What 2.9.49 changes (with app 5.8.123): an answer the Tiiny ends before its end with an error of its own ("Upstream
chat stream failed", "… timed out waiting for data") is asked once more after 10 seconds, where before the task stayed
without an answer for that run.

What 2.9.48 changes (with app 5.8.118): for the app's wording trial the Decision test asks the decision model the
requests the app sends along and hands the raw answers back; the app judges them.

What 2.9.47 changes (with app 5.8.117): the Decision test notes which pairs and messages of the two new sets a model
missed, with the likelihoods it gave, so the app can show them.

What 2.9.46 changes (with app 5.8.116): the Decision test also asks a classification model the project-search set
(16 pairs of a question and a passage: does the passage help?), and the web-and-files set (18 messages: does it need the web, the project's files, or neither?), so the app's two new
switches can go by a result from the NAS.

What 2.9.45 changes (with app 5.8.114): the log line on the Tiiny's daily summary comes only when something but its
two attempt times changed (while a summary ran it came every half minute).

What 2.9.44 changes (with app 5.8.112): small faults found by reading the whole agent line by line.

- The email tool's hours: the first number in what the model gives ("24h", "the last 48 hours"), else 24.
- One of several images that fails after others were made is named in the log.
- A web page with an unknown charset is read as UTF-8.
- The kept loading times and memory figures are read, changed and written in one step.
- A Qwen grader asked again without thinking gets Qwen's values for a round without thinking.
- The encryption report takes a setup without its Tiiny part.

What 2.9.43 changed (with app 5.8.110):

- **A test waits for the Tiiny's own daily summary.** TiinyOS writes a daily summary in hours of its own (yours are
  read from the Tiiny: `GET /kb/memory/schedule` and `/kb/memory/model` with `Host: kb.tiiny.local`, both only read).
  While the Tiiny reports a summary run (a run started whose deadline is still ahead; since 2.9.52 a model listed as
  running alone no longer counts), a test pauses before its next question, model or grade, and goes on 5 minutes after. One pause lasts an hour
  at most, and the same run is then not waited for again. The reading comes from the field names alone, so the log
  gets those fields whenever they change: names, times and state words, never an outcome's text.

What 2.9.42 changed (with app 5.8.104):

- **A test makes way for the phone.** While the phone uses the Tiiny, a test waits before its next question, model or
  grade, and goes on once the phone has been quiet for 5 minutes. It no longer unloads a model the phone is using.
- **A test's model unloaded from outside** is loaded again once the Tiiny is free, and what was lost is asked again
  (up to five times in a test). An NPU fault keeps its own rules.
- **Models still loading are cleared too.** After a stopped test, one that was still loading stayed on the NPU.
- **Taken out of the queue:** the log no longer says that answers are kept; they are deleted with the job.

What 2.9.41 changes (with app 5.8.103):

- **Decision test: the missed questions.** Each model's result names the questions it got wrong, with the depth each
  should get and the one the model gave.
- **The TiinyOS service version with every test.** Read when a test starts and again at its end; a test during which
  the Tiiny was updated says no version.

What 2.9.40 changes (with app 5.8.101):

- **Quality test: a task with an image.** The image goes with the task, and a model that doesn't see images isn't
  asked it (the app's mark stands for its answer: no grade, not missing).
- **New Quality set: a second model checks.** A job that writes tasks can name a second model; it works the tasks
  through, and its reply goes back beside the writer's. Its failing costs the check, not the tasks.
- **Temperature test: the tasks the app sends.** Each with its own question and right answer, the longer task among
  them. An app before 5.8.101 sends none and gets the two conversations of before.

What 2.9.39 changes (with app 5.8.100):

- **No loading back between two jobs.** When a job ends and another can start at once, the models the first one
  found loaded are not loaded back and unloaded again a second later; the next job takes them over and they come
  back after it. If the waiting job is removed, they come back then.
- **Translate test:** an item the grader's answer held no mark for is asked again by itself, once.

What 2.9.38 changes (with app 5.8.97):

- **Translate test:** every translation and every grading goes out with the app's fixed seed and temperature 0, so
  a second run gives the same translations (two runs of one model had given two). A language can bring five texts
  (the fifth: literary prose); the agent takes as many as the job carries.

What 2.9.37 changes (with app 5.8.96):

- **Translate test:** a new kind of job. Each model alone on the Tiiny translates the app's fixed texts in every
  direction between the chosen languages; then the grader marks each direction against the app's key. Texts,
  prompts and the scale come with the job, so the phone's run and the NAS's ask the same. Each graded direction is
  kept if the job is stopped.
- **A model's figures start afresh when it was updated:** its loading times and what it takes of the NPU's memory
  at work. The agent reads the Tiiny's model list every half hour and compares each model's version. Once, at the
  first check, everything kept starts afresh: no figure so far had a version with it.

What 2.9.36 changes (with app 5.8.93):

- **Memory test:** the reading after a load stands as soon as two readings in a row agree within 64 MB (2.9.35
  waited for the third further reading).

What 2.9.35 changes (with app 5.8.92):

- **Memory test:** the reading after a load is taken once it stands: read every 3 s until two readings in a row
  agree within 64 MB, not before the third further reading, ten at most (3 s after a load the Tiiny's figure could
  still be missing).

What 2.9.34 changes (with app 5.8.91):

- **Memory test:** it no longer needs a reading of the empty NPU (with no model loaded the Tiiny's status lists no
  NPU, 22 Dec 2026). The model is loaded alone and read then; the result carries "no_base" when the empty NPU gave
  no figure, and its base is 0. Where the Tiiny does report the empty NPU, that reading is the base as before.

What 2.9.33 changes (with app 5.8.90):

- **Memory test:** the first reading (the NPU just emptied) is asked again for up to 30 s; when no figure comes, the
  job's result and the log say what the Tiiny answered (the fields and the two values, nothing of the device).
- **Loading times:** loading back after a job and a making job's load are kept too; a load is asked about every
  second for its first 20 s (every 5 s before, so a 2 s load was kept as 5).

What 2.9.32 changes (with app 5.8.89):

- **The reuse check** (a job of the kind "reuse"): each model loaded alone and asked twice with the same long
  beginning; the second request's "cached of prompt tokens" and both requests' seconds go back.
- **Loading times kept** (the newest 30 per model, where a job loads a model) and told to the app (`/status`,
  "loads").
- **Room among equals:** among models of the same share in whole percent the one quickest to load again makes room
  first (by name before); one with no measured time after the measured ones. The order is otherwise unchanged.

What 2.9.31 changes (with app 5.8.88):

- **The memory test** (a job of the kind "memory"): each model alone on the NPU in turn; the NPU's memory read
  empty, loaded, while the app's smallest request runs twice (every 2 s, the highest reading), and after.
- **Times for the app's estimates:** each model's decision and temperature test and each pair's speed test say how
  long they took, loading included; a quality test says what its grading took, per grader.
- **Memory seen at work:** with the telemetry's reading (one a minute, no request more) the agent notes how far
  the NPU's memory rises while one model alone works for it, and tells the app (`/status`, "memory").

What 2.9.30 changes (with app 5.8.87):

- **The log says by which route an image came** (streamed or plain), and what the streamed route said when the
  plain one made it.

What 2.9.29 changes (with app 5.8.86):

- **■ Stop for an automation running here** (`POST /run/<id>/stop`; `/runs` lists the running ones as `running`):
  nothing of the run is kept or pushed, models it unloaded come back. Its open question is closed at once.
- **Automation questions are streamed:** the Tiiny cuts an answer asked for in one piece after about 10 minutes.
  A busy or broken-off answer is still asked again every half minute for up to 10 minutes.
- **Images by the streamed route first,** the only one that says why an image failed. Whatever it answers, the
  plain route is asked before a job fails; if both fail, the streamed route's reason is said.
- **Stop now of an image job unloads its model:** only that ends an image on the Tiiny (Tiiny support, 21 Dec).

What 2.9.28 changes (with app 5.8.84):

- **"Only SearXNG" holds for every search.** With the phone set to "Only SearXNG", a web search or a topic's news
  that SearXNG had nothing for still went on to Google News and DuckDuckGo; only headlines kept to it. Now nothing
  goes anywhere else. With "Only the phone", the app no longer sends the SearXNG address to the NAS.
- **Automations ask at low priority,** as chat and research jobs since 2.9.24: a question from the phone goes
  first, and a request the Tiiny breaks off for it is asked again: by the usual three tries, then every half minute
  for up to 10 minutes.
- **A time that isn't one:** an automation or night check set to "25:00" or "07:60" passed the pattern, raised in
  the scheduler and cost that round for every automation behind it, each time. Such a time is now skipped (the
  night check falls back to 03:40).
- **Fits learnt from dropped loads** (as the app 5.8.84): per model the agent keeps the most free NPU memory at
  which the Tiiny dropped its load (`fits.json`). Before its next load into that much free memory or less, the
  first model in the room order goes first, instead of a try that is known to fail. A start that works at that
  level or lower clears the entry. A load that only hung is not learnt.

What 2.9.27 changed (with app 5.8.83):

- **A song is made the way its model needs:** once the model is loaded, the agent asks the Tiiny what kind it is
  (`/v1/music/info`). Only SongGeneration is made with preview and resume; every other model in one request. Until
  2.9.26 the app's mark was taken as it came, and that mark was a guess when the model wasn't loaded: on 21 Dec a
  YuE2 song for the night failed with "config field preview_seconds is not supported by task text2music".
- **Making room:** the decision model no longer goes out while a smaller helper stays (as the app 5.8.83).
- **The night's report:** a failed job you sent again, still waiting at the night's end, counts once (among those
  that wait), not as failed too.

What 2.9.26 changed (with app 5.8.82):

- **The night's report counts every job that finished:** a night job is noted in the night's record when it ends.
  The phone may bring it in and delete it on the NAS before the night is over; the report and its push still count
  it. Until 2.9.25 such jobs counted as nothing: on 20 Dec two finished, the log said "0 job(s) finished", and no
  push came. A job you take out with ✕ is not counted, as before.

What 2.9.25 changed (with app 5.8.76):

- **A load that hung costs the right model:** when a job's model doesn't finish loading beside the others, the agent
  unloads one other model and tries once more. That model is now the first in the one room order (the helper, then
  the decision model, the other small models the largest first, the main chat models) that takes 10% of the NPU or
  more. Until 2.9.24 it was the biggest other model, the helper last.
- The part that runs a job (start, stop, the night's end) has its own file, `parts/run.py`.

What 2.9.24 changed (with app 5.8.73):
- **Jobs at low priority:** chat and research jobs send `"priority": "low"`, so an ordinary chat request on the
  Tiiny breaks their answer off (Tiiny's developer pages). The agent waits 15 to 60 s and asks again, up to 10 times.
  The tests keep ordinary priority.
- **A cut answer is no longer taken as whole:** an error line the Tiiny sends in a chat stream ends the answer as
  cut: the step fails and says what the Tiiny sent (it passed for a whole answer before).
- **The decision model gets 60 s** (30 before), as Tiiny's developer pages advise.

What 2.9.23 changes (with app 5.8.71):
- **The status less often while nothing is loaded:** after 11 minutes with no model loaded and nothing running, once
  in 5 minutes for the watcher, the alerts and the telemetry row together.
- **The Tiiny's clock isn't trusted for NPU faults:** its stamp only tells one fault from another; times are the
  agent's own (`npu_fault_seen.json` beside the other data keeps when each fault was first seen).
- **Prompt reuse in the log:** one line for a prompt of 4,000 tokens or more.

What 2.9.22 changes (with app 5.8.70):
- **Fewer requests to the Tiiny:** the watcher, the alerts and the telemetry row of one round share one status
  reading; the model list is asked for with its closing slash (without it every such request went out twice).

What 2.9.21 changes (with app 5.8.69):
- **Telemetry at the pace of the load:** a row every 15 seconds while the NPU is busy (the rule the temperatures are
  read by), once a minute otherwise; one short read-only status request per row. The app's longer views are thinned
  by time.

What 2.9.20 changes (with app 5.8.67):
- **Alerts:** the agent watches what the app sets under Settings → In the background → Alerts: heat above a mark,
  and the NPU's load above or below a mark for a set time. It tells by ntfy (so set an ntfy address) and keeps each
  alarm 7 days for the app's Telemetry graph (`alarms.jsonl` beside the other data). Work the app or the agent
  started is left out of the NPU alerts unless "Also for my own work" is on: the agent knows it by its own running
  job, by the names the Tiiny lists the tasks under, and by the app saying so while it works. For the NPU's load it
  asks the Tiiny's status (one short read-only request) every 15 s while the NPU works or a job of its own runs,
  and every minute otherwise, only while an NPU mark is set; the temperatures are read at the same pace (every 20 s
  while busy until 2.9.19).
- **Calendar:** a cancelled event (`STATUS:CANCELLED`) is left out, also one cancelled meeting of a series. An event
  you declined is marked "(declined by the user)", where the link carries your own answer (an `ATTENDEE` line with
  `PARTSTAT=DECLINED` under one of your email accounts' addresses, or under the calendar's name where that is an
  address). A list cut at 120 events says so.

What 2.9.19 changed (with app 5.8.65):
- **One order for making room, the app's:** the helper first (the app names it, 5.8.65), the decision model after it
  (only when the helper goes out before it; without one, after the other small models), the other small models the
  largest first, the main chat model last. Until 2.9.18: the smallest model that frees enough, the helper and the
  decision model last. With an app before 5.8.65 no helper is named; it then counts with the decision models.
- **One order for loading (back):** the small models the largest first, then the main chat models, the helper last
  (2.9.12 to 2.9.18: the smallest first). For models loaded back after a job, for a test's own models and for Load
  ahead. Which models are main chat models comes from the Tiiny's list; when it names no kinds, a model with 20% of
  the NPU or more counts as one.

What 2.9.18 added and repaired (with app 5.8.60):
- **A tool call that comes as text is read:** now and then the Tiiny passes a model's request for a tool on as words
  (`<tool_call>…`, in the model's own notation or as JSON) instead of as a call. An agent, and a Chat job's lookups,
  carry such a call out. Only a complete call of a tool that was offered counts; anything else stays as it came.
- **Unreadable arguments are said to the model:** it is asked to send the call again; the tool doesn't run with
  nothing.
- **Quality test: a cut answer is marked** (`cut` in the answers): the answer of a model that doesn't think, or of
  one asked again without thinking, that stopped at the task's length limit. Graded as it is; the app shows ⋯.
- **Emails: the sender's name against its address:** agents and processes that read email get the app's sentence
  (say where a name and its address don't fit).

What 2.9.17 added and repaired (with app 5.8.57):
- **May unload other models:** an agent or process with this switch on (set in the app) makes room for its model as
  a night job does, and what was loaded before is loaded back when it's done, also when it fails. Off, as before: it
  fails and says which switch. Nothing is unloaded while the phone holds the Tiiny or its NPU is working for
  someone: that run fails and says so.
- **Its name on image and video requests** (`app_id`, as on chat requests since 2.4), so the Tiiny lists that work
  as the NAS agent's. Whether the Tiiny takes the name on these routes isn't documented: a request it refuses for
  it is sent once more without, and that route then goes unnamed (one log line says so).
- **"The Tiiny's NPU restarted"** instead of "The Tiiny restarted" when the NPU reported a fault while the Tiiny
  itself kept answering; the note no longer speaks of a locked Tiiny then.
- **The Tiiny's other address sooner:** connecting has its own limit of 8 seconds. Before, a request allowed ten
  minutes for its answer waited ten minutes at an address nothing answered at before the other one was tried.
  A job's own requests (an image may take an hour) have the same limit now and try the other address as well;
  they had neither.

What 2.9.16 adds (with app 5.8.37): the temperatures are read every 20 seconds while the Tiiny's NPU works (the app
says so, or the agent's own status reading shows 10% or more), and once a minute when it idles, as before.

What 2.9.15 adds and repairs (with app 5.8.36): each NPU fault the Tiiny reports is kept for 7 days with the
telemetry (its time, the Tiiny's name for it, the models loaded then) for the app's graph. In a Quality test, answers
that failed in the minute before an NPU fault aren't counted against the model: they are asked once more when the NPU
is up again; a second fault with the same model leaves its open tasks open, marked as an NPU fault. The night check's
fault time is in the phone's time zone (2.9.14 used the container's clock).

What 2.9.14 repairs (with app 5.8.35): the night check's NPU line. The Tiiny keeps its last NPU fault in its status
until the NPU restarts again, and the check reported it as a fault every time, also a day later. Now a fault from over
an hour ago is said with its time and counts as fine; a recent one is reported with its time.

What 2.9.13 repairs (with app 5.8.32): a model that has just been started is waited for. 2.9.12 took the first
model of a test for "dropped" while it was still loading (it looked only at the Tiiny's running instances for 15 s; a
model just started is in the "pending" list first), so its answers were missing. Now both lists count, and a load is
only called dropped after a full minute.

What 2.9.12 added (with app 5.8.31): tests keep what they have. Each finished model, pair, answer and grade of a
test is stored with its job as it comes. A stop keeps it ("Stopped by you: 12 answers and 4 grades are kept") and is
never logged as a failure, in any kind of job. A night job the night's end cuts off goes on the next night where it
stopped, not from its start. In the quality test a model or grader that won't load costs its own part, not the whole
test, and ten to twelve answers side by side get more room to grade (24,000 tokens, 48,000 for long ones, never more
than the grader's context window leaves). Models are loaded one after the other, the smallest first: in tests, when
the earlier models come back after a job or a night, and for load ahead. A model that doesn't load is logged with what
the Tiiny reports and its NPU memory, tried once more, and then left until something changes. Telemetry asks every
minute again after a miss (it rested an hour after three), counts the models loaded, and records the Tiiny's own
temperature and power (`w`) from the day the Tiiny fills them. A topic's news comes from the phone's edition, with
the world's added when that has fewer than three items. In automations, long web pages are condensed by the helper
model the app's speed test recommends for the main model, when that helper is loaded (emails and the calendar never
pass through a second model). Calendars: a moved meeting of a series shows once. No "Night shift" notice when nothing
finished. And smaller repairs from the review (see the release notes).

What 2.9.11 added (with app 5.8.30): telemetry. Once a minute the agent asks the Tiiny for its status (one short
read-only request: NPU and CPU load, memory, models loaded) and adds the hottest sensor from the temperatures it
reads anyway; 7 days are kept in `/data/telemetry.jsonl` and shown in the app under Activity → 📈 Telemetry. The
app's switch turns it off. And the Tiiny's second address. A Tiiny on Wi-Fi and on a network cable has two; when
it can't be reached at the first and something answers at the second (the app sends both), the agent uses the second
for everything until the app sends its setup again. The API key only goes to an address the app sent.

What 2.9.10 added (with app 5.8.29): the encrypted connection is closed as soon as the answer is out (2.9.9 left it
open, often for minutes; the app sent its next request into the old connection and gave up after 15 seconds with
"timeout", most of all when removing a job right after reading its result); up to 128 connections may wait at once
instead of 5; an answer that takes more than 5 seconds and a
connection turned away (more than 16 at once from one address) are written to the log; an automation without a chosen
model takes only a loaded chat model by the Tiiny's own list of types (it once took Parakeet, a speech model, and
failed with "does not support chat").

What 2.9.9 added (with app 5.8.28): the temperature test runs on the NAS (up to nine models in turn; the measurements
go back and the app writes the report); the decision test asks chat models with the question quoted, to rate and not
to answer, and counts the replies that answered instead; a test that is running pauses between two of its models for
an automation that waits (the models loaded before come back for it), and an automation that still waits 15 minutes
says behind which job; headlines without a topic come from Google News' top stories in the phone's language and
country (with "Only SearXNG" on the phone, from SearXNG alone), lists and front pages left out, and Google News links
are shortened to the article's own address where the link carries it; the quality test's grader gets the fixed seed
too, and its second try after running out of room carries a penalty against repeating; a long email list in an
automation says where it ends instead of being cut mid-mail; the night check no longer ticks the calendar when one of
several didn't answer. Security: the request line and headers must arrive within 30 seconds in all (a device sending
a byte now and then could hold a connection open for good); everything the agent keeps is readable by its own user
only (0600; set once at the start for files already there); a password inside an address never reaches the log.

What 2.9.8 adds: an agent automation asking for news without a topic gets the top news (an empty search went to
SearXNG and failed); a model's own sampling values from the app (Models → ⓘ → Sampling: a temperature for thinking,
one for the answer) are used for the NAS's jobs and automations.

What 2.9.7 adds: a Tiiny answering 502 (locked after a restart) is one night-check item, "locked after a restart", and
its push says just that; the NPU isn't asked then.

What 2.9.6 adds: the night check starts nothing new after 75 seconds (what's left is marked as not tested in time) and
skips its own run when the app's nightly test asked within 2 hours; the night shift's push says only how many jobs were done; a
busy minute no longer costs load ahead its hour; wrong tokens from many addresses (200 in 15 minutes) get no answer;
an empty automation list doesn't wipe a single one either; the Tiiny's API key goes over plain http only to private
addresses in jobs too; `/health` says `tls` only when the agent speaks it.

What 2.9.5 adds: a night check at 03:40 (the Tiiny, the NPU, temperatures, email logins, calendars, SearXNG's age,
the disk; a push when something fails; `GET /check`, `?now=1` runs one), a push after it restarted without shutting
down properly and when the Tiiny seems to have restarted by itself, no answers for 15 minutes to an address after 10
wrong tokens, pages and emails to the model in parts (`email_text` reads one whole), ⏩ Answer now for a running
chat job, an empty automation list from a new phone kept from wiping its list, and results older than 90 days gone.

Lost the token? The NAS still has it: `grep AGENT_TOKEN ~/tiiny-agent/docker-compose.yml`, or from the running agent:
`sudo docker exec tiiny-agent printenv AGENT_TOKEN`. After **🔑 New key** in the app (agent 2.9.0) the agent uses a new
token kept in its data volume instead: `sudo docker exec tiiny-agent cat /data/token`. Changing `AGENT_TOKEN` in
docker-compose.yml and deploying again replaces that one (agent 2.9.1): the way back if a token was seen.

## New key, events (agent 2.9.0)
- **🔑 New key** (Automate → Connectors → NAS agent): the agent makes a new token and certificate, sends them to the
  app that asked over the encrypted link, and starts again with them (in the same container; a stop at any moment
  leaves the old key or the new one, never half). The app pins the new certificate once the agent shows it. The old
  token stops working; another app using the agent needs the new one. At most one new key every 5 minutes, and none
  while a job or automation runs (2.9.1). If the answer can't reach the app, the new key is dropped and the old one
  stays (2.9.1).
- **Events:** the app waits on `/wait` while it's open and hears at once when a result or a job changes, instead of
  asking again and again, also when a job starts. After a restart (`boot` differs) it reads everything anew.
  `/status` names the agent's `features`, so the app knows what it can do.

The agent is `agent.py` and its parts in `parts/` (one program: `agent.py` runs them in order in its own namespace).
The image is built from this folder by GitHub Actions (`ghcr.io/jacoposmo/tiiny-remote-agent`). If you'd rather build it
yourself, replace the `image:` line with `build: https://github.com/JacopoSmo/tiiny-remote.git#main:nas-agent`.

## Encrypted link and backups (agent 1.7 and newer)

- **Encrypted link:** the agent makes its own certificate on first start (kept in the data volume, `/data/tls`). The app
  trusts the one it meets first and from then on only that one, so the token, your Tiiny key and the email password
  travel encrypted on the home network. Check it once: the agent's log shows "Certificate fingerprint …"; the app's
  **Test** shows the same characters. After the app has used the encrypted link, the agent refuses unencrypted requests
  (only `/health` stays open). Set the agent up from scratch? Tap **Forget certificate** in the app. To allow unencrypted
  requests again (an old app), delete `/data/tls/https-only`.
- **Backups:** Settings → Privacy and backup in the app. The phone encrypts everything with your backup password before it
  leaves; the agent only stores the files (`/data/backups`, the newest five, at most 20 GB each) and can't read them.

## The Tiiny's temperatures (agent 2.1)

The Tiiny's web services don't hand out its temperature sensors, but any user on the Tiiny can read them. The agent makes
its own key on first start (`/data/ssh`; the private part never leaves the NAS) and logs in to the Tiiny on its SSH port
(3588) once a minute, every 15 seconds while the NPU works. You add the key to the Tiiny once: in the app, **Automate → Connectors → Set up temperatures**. The guide goes by
Tiiny's own SSH (`tiiny ssh enable` on your computer, with your own key; Tiiny's terms for SSH apply; read them before
you enable it) and then gives one command that adds the agent's key line.

On the Tiiny the key is limited to one command that prints the sensors (`restrict` plus a forced command): it can't open
a shell, forward ports or run anything else, so even someone who took the NAS couldn't use it for more. The AI module's
own sensor isn't read: its vendor library is what the Tiiny uses to reset a stuck NPU. To stop it, delete the key's
line from `~/.ssh/authorized_keys` on the Tiiny.

## What it does and doesn't

- **Jobs** (agent 2.0): at most 50 waiting; one at a time; Stop from the app after the current step or at once. Made
  files wait in the data volume (`/data/jobs`) until the app has fetched them, at most two weeks. When the Tiiny reports
  an NPU fault during a job, the app is told which models were on it.

- **Processes:** news or web search (your SearXNG if set in the app, else DuckDuckGo), calendar (iCal link; daily,
  weekly, monthly and yearly repeats included), email (IMAP, read-only, every account the app sends) → the model → the result.
- **Agents:** a goal and tools (web search, news, open pages, calendar, email) in a loop, up to 12 steps or 15 minutes.
- **Models:** uses the chosen model, loads it if there's NPU room, or any loaded chat model. It unloads another model only for an agent or process with "May unload other models" on.
- It doesn't unlock the Tiiny after a restart; the app (or the NAS's `tiiny login`) does that.

## Safety

- Every request needs the token (compared in constant time; wrong tokens are slowed down). Without a token of at least
  16 characters the service won't start.
- It holds your Tiiny's API key and the email password: its files are readable only inside the container. Keep port
  8765 on your home network (don't forward it on the router); reach it from outside through your VPN.
- Agents only open links from their own search results, never pages on your own network, treat page and email text as
  data rather than instructions, and don't go online again in a run once they've read your calendar or email.
