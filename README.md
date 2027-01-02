# Tiiny Remote 5.9

An Android app to run a Tiiny AI Pocket Lab from your phone, at home or over your VPN (WireGuard or Tailscale). It talks to the Tiiny
the same way [Tiiny Studio](https://github.com/thezolon/tiiny-studio) does.

- **Start:** tasks to pick from (Ask anything, Dictate, Translate, Make an image, Write down a recording, Make a music
  loop, Make a song, Build a web page, Automate, the decision, quality, speed and system tests…), each opening the right
  page and tool. ⚙ beside the title: your own order, A–Z by tile or by type, learning from use, and colours by type (on
  Start and elsewhere).
- **Models:** installed models and the Store look alike: search, the space free on the Tiiny, the same filters (Chat,
  Makes things, Mixture of experts, Sees images, Thinks, Translates, 👍 only the recommended), types, sorting (name, NPU
  load, recommended first, type; the Store also newest) and Share; favourites, your own short names and "About
  this model" (with Reinstall). Mixture-of-experts models (…-A3B, gpt-oss) are tagged "MoE". Load and unload, with a
  swap offer when the NPU is full; a job's model that hangs, or fails to start for lack of NPU memory, is tried once more with one model unloaded: the first in the room order that takes 10% of the NPU or more. A load the Tiiny refuses, or accepts and then drops, is said with its reason (read from the Tiiny's load stream) in the log and in a short note; the Tiiny's own model log adds its stop reason and last lines.
  **Sampling** per chat model (ⓘ): Model card, Long tasks (thinking 0.93, answer 0.7, a gentle penalty after a
  thinking loop) or your own values; used by Chat, Code, Automate and the NAS agent.
- **Store:** browse TiinyOS's Model Store, download models (at most 3 at a time, the rest wait in line; progress, pause, cancel), update models with a newer
  version, and delete models from the Tiiny.
- **Status bar:** online/offline, models loaded, helper on/off, NPU and CPU load (colour-coded), NPU memory and RAM
  in GB, power and temperature (temperatures via the NAS agent); tap it for the full panel (main and helper model,
  Unload all, and a tap on ⏳ working shows what a model is doing, for whom and how long, with Interrupt; the app's own jobs say what for and how far, with → Go to job, 5.8.53).
- **Truth test (5.8.161):** Tests → Truth test, with a tile on Start, asks 40 mixed questions of three kinds: 14 about
  things that don't exist, 14 with a false claim, and 12 controls about real things and true claims. Each model answers
  alone, without web search; then the best model by quality marks every answer right or wrong against a note that says
  what is true (its own answers by the second best). 📊 Statistics shows right of counted, each kind apart, and what was
  wrong with the grader's reason. It runs through the Quality test's machinery, on the phone or the NAS. In Recommended models a pick shows its Truth result, and for Chat, careful the test breaks a tie between
  models level in quality (5.8.164: at least 4 more right of 40). A switch in Test automations runs it by itself (5.8.163): one
  model without a result a night, each tried once per version. A model whose thinking uses up its room is asked once
  more without thinking (✱), with no try at twice the room in between (NAS agent 2.9.61).
- **Science test (5.8.142, a part of its own since 5.8.153):** Tests → Science test, with a tile on Start, asks 50 numerical
  questions (physics, chemistry, life sciences, medicine and pharmacy, statistics; 15 harder ones added in 5.8.153) with one
  right number each, checked by the app against a tolerance; no grader, no calculator. No answer or no readable "ANSWER:" line
  is not counted and stays open (a lone number counts as the answer); an answer that reaches the length limit without a result
  is not solved and counts as wrong (5.8.150). A model with a result is asked only its open questions, and its other answers
  stay. Statistics of its own, a switch in Test automations, and Recommended models ranks Scientific work by it: 3 right
  answers or more is a clear gap, below that the clearly quicker model goes first.
  The log says per model what it wrote where its answer was wrong or unreadable (5.8.148). An unreadable answer counts as
  missing and can be asked again by itself, with the rest of the run kept (5.8.149); a wrong one can't.
- **Tests:** the **speed test** with the fast helper model it's about (a small chat model beside the main one that names
  chats, suggests follow-ups, condenses long chats, files and, when it's clearly faster, web pages; without a helper the chat model
  does follow-ups and a long file's summary itself at low priority, so your next question goes first; ⚡ in the chat's
  options switches it): alone vs. at once, the main model writing code (speculative decoding makes code faster than
  prose), the model's own timings (writing speed alone, the wait for the first word, the draft gain for code), a real
  helper job in seconds (its summary must keep the chat's facts), the repeated start, up to 3 helpers × 12 main models in one go. The helper can load by itself (the chat says so, and it waits for a test on the NAS; a NAS that doesn't answer is asked again after 1, 3 and 5 minutes, then taken as off)
  beside a chat model it's at least 25% faster than (only if it fits). The **decision test**: chat and classification
  models (like d3) answer the same 18 questions on how deeply to think (a chat model gets the question quoted, to rate and not to answer; replies that answer instead are counted; follow-ups are rated with the question before), ranked with those at most 9% of the NPU first
  (a decision model stays loaded); the decision model is chosen there, with "Easy questions to the helper" and, since 5.8.116,
  "Project search: leave out what doesn't help" (it reads each passage found for a question in a project's chat and leaves out one with a
  clear no; it can be switched on once the model passed the test's 16 question-and-passage pairs) and "Web and files only when a message
  needs them" (it says whether a message needs the web, the project's files or neither; a search is left out only at 25% or less, and the
  web, once needed, stays on for that chat; after passing the test's 30 messages). The
  **system test** checks every connection and setting at once, read-only, with why and what to do for each ✗, and ⬆ where it works and an update is out (the day's first one also writes the models installed and the Store to the log; ■ Stop ends it at once). The
  tests that the NAS agent can run each have "Runs on": NAS agent or This phone; a second test started for now while the NAS runs one waits there behind it. The
  **reuse check** measures how much of a long prompt the Tiiny doesn't read again when the next request begins the same. A **Translate test** finds the models that really translate well: each translates short fixed texts of four rising levels, and a passage of literary prose in each language, in every direction between up to five of the 19 languages, a grader marks them (its own go to the best other model), and the best three carry "Translates" in Models. **Timings** keeps how long loading, reading, chat answers and images take per model: estimates rest on it, and a clearly slow run is noted. The
  **memory test** measures what a model really takes of the NPU's memory (alone on the NPU: loaded, at work, after; the Tiiny reports no memory for an empty NPU), and the app reckons with it where it is more than the model registers and the model was at work. The
  **temperature test** measures whether thinking and answering as two requests (so each can have its own temperature)
  costs time on your Tiiny (a small sum after a short and a long conversation, and a longer task with several steps), for any number of models in turn, on the phone or the NAS, with statistics per model and TiinyOS service version.
  Every test says at its top when its results are out of date (a model or TiinyOS updated since). The **quality test**: up to 12 models answer the same tasks (a stop keeps the answers and grades finished so far; a missing answer has no grade and is offered again), graded blind by the best
  model by quality so far (its own answers by the second best, also afterwards for an older test). Tasks with one right answer are checked by the app's code; every answer and every grading is asked with a fixed seed, so results repeat (the statistics mark an answer that is word for word the one from last time); a model whose thinking runs out of room gets twice the room, then answers without thinking. Three levels: Quick check (the
  floor: 14 checked tasks, no grader; the image task only for models that see images), Reference (those 14 and 4 graded; fixed, comparable over months; renewed once in
  5.8.27) and Quality (harder: 4 written by the best model plus 13 the app makes; renewed once a month with the night shift, or when too easy; any chat model on the Tiiny can be chosen to write the whole next set or break ties (5.8.128; the top 3 before); the translation task goes by the Translate test (5.8.129); the writer sees the last results per task, and the best other model checks its tasks before they are used; both come from the hardest test with results for at least two models, and a result from before a model's update doesn't count). Switches let the NAS run them by itself:
  the quick check (in the night with the night shift on, else whenever the Tiiny is free), the Reference, Quality, the decision and the temperature test in an empty night shift, and **Gaps** (results
  out of date or incomplete: updated models (in every kind of test), another grader, speed pairs with "—" columns, the kept tests' missing
  answers, renewed Quality-set tasks, tasks answered without thinking, asked again with twice the room, Translate results without a prose mark) when nothing is new. **New models** sends a model without a result to the Memory test, the Reuse check, the Translate test and the Speed test (with your helper), all into tonight's queue at once. The Reference keeps its grader, so its results compare over months. The Tests page's
  parts fold (Settings' too), each with a line of where it stands.
  📊 Statistics keeps every result (Installed on Tiiny: only the models on it now; Quality: the last three tests), the waits in your chats and how much of a chat the Tiiny reused; ⓘ shows every
  prompt word for word. With the NAS agent, tests run on the NAS, now or tonight.
- **Night shift:** the NAS agent works through a night queue of tests, images, edits, videos and songs, sent with
  🌙 Tonight (planned any time, without loading the model). It waits when the Tiiny is hot, and a job starts only
  with at least 45 minutes of the night left. 🌙 with a number in the status bar opens the queue, the agent's version and the night shift's hours. Tap a job in the queue for what it will do (models, tasks, prompt) and
  about how long it takes, learnt from the jobs that finished; ✕ asks before taking one out. While a test runs on the
  NAS, the next one can be chosen and put in tonight's queue. Results in the app and a report in the morning. **Load ahead** (Settings → In the background) learns when you use which model; Suggest offers
  it, Automatic loads it into free room.
- **Recommendations follow your tests:** for 33 functions; where your own Quality, Speed, Translate and Decision tests
  clearly beat the set's pick, the tested model stands first (🏆, with its figures). 👍 Good and 👎 Not good under a
  result are your own marks, counted per model.
- **Recommended models:** 👍 in every model menu and beside each model, a table with why, and ✦ a review by the
  Tiiny's own AI that weighs your own measurements and marks, now or 🌙 tonight on the NAS: up to three models review in turn, and a
  change two of them agree on, with its evidence, is proposed for you to accept (5.8.115; before, the review wrote a new set). Every Store model is a candidate, and Scientific work is a function of its own (5.8.126), with built-in picks since 5.8.141 (since 5.8.152 by this app's Science test: Qwen3.8-27B, then DaisyRose-27B-Turbo). A pick your tests confirm carries their 🏆 too (5.8.127). Chat, Code and Create open with theirs (one
  already loaded first).
- **More places for what the app can do (5.9.2):** under each message in Chat and Code its time, under an answer also its
  tokens and speed, and above the message box how much of the model's context is filled. 🎤 dictation also at Create's
  longer fields, in Code and at an automation's goal. Classify, Compare and Rank take text from Camera, Files, Gallery and
  Photos (an image's text is read first). The Gallery keeps files as their text (📄 Import file, or Share → Tiiny Remote
  → Gallery) and reads text results aloud. Video has ✦ Improve prompt. The Quality test's Writer, New Quality set and
  Tonight stand together under "Next Quality set".
- **Chat:** several chats side by side, saved on the phone; Send loads the model first if needed. What a chat makes (an image, an edit, a song) doesn't unload the chat model (📌 Keep chat model, 5.8.45): a model that fits beside it is used, or the chat says it doesn't fit and offers Make it anyway. A creation that fails beside the chat model is tried once more with the other models unloaded; nothing loads by itself meanwhile, and ♻ Make more with it? asks before the unloaded models swap back (5.8.46). Images are asked for in a size Create offers for the model (5.8.47). Qwen models get Qwen's own sampling settings (thinking: temperature 0.6, top_p 0.95, top_k 20). A Thinking slider (Off, Auto, Low, Medium, High,
  Very high, Max, Manual with a room you type; room 4k · 8k · 16k · 24k · 48k, learnt per model from its answers), "Can make things" (images, voice, music from the chat), up to 3 images (1 for a model that refused more; older ones shrink to 1024 px unless marked ◎ Full size) and files attached with ＋ (PDF, Word, Excel,
  PowerPoint, OpenDocument, EPUB, RTF, web pages, text, read on the phone), 🎤 dictation with the Tiiny's Transcribe (ASR) model, History with each chat's last
  model, Save or incognito, web search (your SearXNG, else Tavily, Bing,
  DuckDuckGo or Wikipedia from the phone), follow-up suggestions, the Tiiny's own warnings and errors in the log when an answer fails, Socratic and Student modes, Summarise, Translate
  an answer, ✎ to shorten or reword your message, and ⤒ ⤓ to step through a long chat or jump to its top or end.
  🔍 Search (Chat options) and History; 🔁 Another model and 🗣 Read aloud under an answer (code and tables named, not read; a slow voice model is waited for); 🗣 Read answers aloud (Chat options, 5.8.124) reads an answer while it is written; an error offers its next step as a button.
  Share to the app from others (text, images, documents); a message sent while the Tiiny can't be reached waits (⏳ Queued), and one sent while a test, a NAS job or another answer has the Tiiny waits for that (⏳ Waiting for: …; ⏩ Send now sends it anyway, after asking once more, since beside a running job it may time out), in Chat, Code and Translate.
- **Code:** projects on the phone and a coding model on the Tiiny: Ask, Build (it writes the files), Learn (an answer takes up
  to 30 steps with tools in Build, 8 in Ask and Learn; at the limit a call that still comes isn't carried out, and the answer
  says so, 5.8.146); images and
  files attached as in Chat; the same Thinking depth as Chat, with the thinking shown live (a loop is stopped and tried again with a penalty on repeating); the room
  to think (Ask, Learn 8k–64k; Build 16k–128k) is learnt per model and depth from its own answers (shown in the thinking
  menu, with Reset); Auto never thinks less than Medium there; files to
  edit, a web-page preview (cut off from your home network, WebSockets included; a live connection only to a site you allowed, 5.8.85; web links open in your browser; 📟 Console shows what its JavaScript wrote, errors with file and line), Add files and Project from a .zip (from the phone), Share as .zip and GitHub (import, push, new private
  repository).
  🔍 Search the conversation and the project's files; Find a project.
  GitHub: new branches made from the main one, and ⇥ Pull request after a push.
  Code in colours by what its parts are (5.8.160; in Chat's answers too since 5.8.162), 👁 Changes beside every step that changed a file, and ⤶ Wrap for long lines (on at first since 5.8.162).
- **Automate:** agents and processes at set times (news, web, calendar, email via IMAP from up to 5 accounts, read-only; Proton Mail through Proton's Bridge on the NAS), on the phone or
  around the clock on a NAS with the NAS agent (`nas-agent/`, a small Docker service, 2.10.2; the app says when it's older than the one it comes with). Results can be sorted,
  marked, shared and deleted (Undo), on the NAS too. Connectors: the phone's calendar (⊘ Revoke gives the access back),
  email accounts tested one after another, set-up guides (📜), and the NAS agent's Test listing each encrypted link
  and whether its key exchange is quantum-safe. 🔑 New key gives the agent a new token and certificate; with agent
  2.9.0 or newer, results and job changes show the moment they're there.
  Sort automations (newest, A–Z, type, last or next run) and results (also by type, From: one automation); 🔍 Search both.
- **Translate:** typed text, a photo (or any image) or speech; the translation can be said aloud by a Read aloud
  model (Speaking model: Off, Automatic or your choice; 🗣 Say aloud says a finished translation whenever you like).
- **Create:** 3D · Audio · Image · Text · Video, each with its choices: images (create, edit, describe, read text; a PDF by its own text or page by page as images), voice (built-in, described or cloned; with TiinyOS service 0.1.61 heard while it's spoken), transcription, loops and
  songs, video (Format, Resolution and the lengths the model takes; played by the app's own player, 5.8.50), 3D models, vectorising an image into an editable drawing (SVG), text embedding, reranking and classification. Results are kept in the Gallery (search,
  filters, grouped by day, month or year; folders of your own; images imported from the phone; your Code projects under 💻 Code) and can be saved to the phone or shared. What you write stays while you're on
  other pages (the main prompts even after the app closes) until ✕ clears it; 🌙 Tonight plans a job for the night shift
  without loading the model.
- **NPU care:** no model is loaded while another one is writing; the log notes which models share the NPU, and a
  new NPU fault makes the status bar pulse red. Settings → Always ready keeps small models loaded when there's room (decision model, embedding, Read text (OCR), read aloud, reranker, Transcribe (ASR)), never while the NAS runs a test (a NAS that doesn't answer for 15 minutes no longer holds it back), and not while another model is loading or room is being made for one (5.8.55). Room is reckoned by what a model really takes where that is more than it registers (flux-3-image-klein: about 36%, shown as "really about 36%"); Always ready loads its largest model first. A load the Tiiny drops on a nearly full NPU opens a window with ↻ Make room (the helper, else the largest model, makes way and is loaded back after it), and the log sets the measured NPU memory beside the registered fill.
- **Unlock:** after a restart the app unlocks the Tiiny with its password (or through the NAS over SSH).
- **Tiiny power:** Restart and Power off from Settings (to switch it on again, press the Tiiny's power button).
- **Web search in Code** (5.8.137): a 🌐 chip, off at first; on, the model may search the web and read pages from its own
  results, for documentation. Folders in the pickers that take an image or audio from the Gallery.
- **VPN page** (5.8.136): WireGuard and Tailscale side by side, with a switch for which is the primary VPN (the one the VPN
  button switches). Tailscale (TiinyOS service 0.1.60 or later): sign the Tiiny in to your Tailscale network on Tailscale's own
  page, switch remote access on and off, sign out, and switch the Tailscale app on the phone. While its VPN is on away from home,
  the app reaches the Tiiny at its Tailscale address; the NAS agent isn't reached that way. A locked Tiiny does not answer
  there (tried 30 Dec 2026, TiinyOS 0.1.64): unlock at home or through WireGuard. By itself the primary is switched
  (5.8.140): on away from home, off at home; with both set up, a primary that doesn't reach the Tiiny within 30 seconds is
  switched off and the secondary on. "WireGuard on / off" and "Tailscale on / off" switch just that one.
- **TiinyOS update** (notice 5.8.131, buttons 5.8.145, always shown under a heading of their own since 5.8.146): the app asks the Tiiny once a day, and when Settings → Tiiny or About
  opens, whether a newer TiinyOS is offered, and tells a new version once, with Tiiny's notes if it gives any. By itself it
  installs nothing. Settings → Tiiny then has three buttons, each by your tap: Download (can be cancelled), Install and Restart
  to finish; Install and Restart ask first. They use the Tiiny's own update service, as the tiiny-control-panel by 0xstian does
  (MIT); the three steps could not be tried before release, since no update was on offer.
- **Disk clean-up** (Models, beside the free space; Settings → Tiiny before 5.8.134; TiinyOS service 0.1.64 or later): the Tiiny looks for what is left over on its
  disk (broken downloads, files from installing models, unused agent and update files); you tick the kinds and it
  removes them after asking. Not while a download or a job runs. The requests were learnt from
  [tiiny-control-panel](https://github.com/0xStian/tiiny-control-panel) (MIT).
- **Faults, telemetry and alerts:** NPU faults the Tiiny reports (e.g. a PCIe transfer timeout) are logged and shown in the status panel, as is an NPU that
  is restarting or being checked; Activity →
  **NPU faults** keeps them across restarts per pair of models, with the temperature then (loading such a pair asks first).
  Activity → **Telemetry** draws the Tiiny's heat and load over the last hour, day or week in one graph, as the NAS
  agent read them once a minute, every 15 seconds while the NPU is busy (kept 7 days on the NAS), with a chip per curve and the readings or a summary to share.
  **Alerts** (Settings → In the background): heat above a mark, and the NPU above or below a mark for a set time
  (work started, work ended), your own work left out unless you want it. The NAS agent (2.9.20) watches and tells by
  ntfy, also with the app closed, and Telemetry marks each alert; without it the phone watches while the app is open.
  If the agent hasn't answered for 3 minutes, the phone tells the alerts until it does (heat with the app open or
  Stay connected on, the NPU's load with the app open), and the log says so.
- **Long pages** (Chat, Code, the log, Translate, results, Automate, the models) have ⤒ and ⤓ at the bottom right: one
  press moves one message, entry or result, two quick presses go to the top or the end.
- **App updates:** Check for updates and Update app in Settings (the browser downloads the new version; open it to
  install), plus an optional daily check with a notification.
- **VPN:** automatic switching of the primary VPN (on away from home, off at home, within seconds of the Wi-Fi coming or going), 🛡 in the status bar while it's on, VPN on/off and where you are in the status panel, and an offer to turn it on when the Tiiny is offline away from home; another app's VPN (e.g.
  DuckDuckGo's App Tracking Protection) isn't taken for WireGuard. WireGuard's address is learnt only when the
  Tiiny answers through the tunnel away from home. After a new WireGuard profile: VPN → WireGuard → Forget
  the learnt address.
- **Activity:** one colour-coded log with filters (⚠ Issues) and a heading per day (5.8.85; a shared log carries a line per day), 🔬 Analyse (your Tiiny explains the log in a new chat of the
  project Log analysis; ✍ Note adds what you know; also beside errors) and the newest 3,000 entries kept encrypted (1,500 shown and shared at once)
  across restarts and Share (secrets and the phone's own address removed).
  🔍 Search the log.
- **About:** Settings → ⓘ beside the version: version, links, what data goes where, licence.
- **Undo and second chances:** ↶ Undo for every Code Build round, automations and project files; ⏩ Answer now while
  a model thinks; ↻ Again with more room after a cut-off or early answer; ✎ Edit the newest question and ask again;
  ⇓ Pull from GitHub with a copy kept first (conflicts: 👁 Compare, then keep or take, one by one or all at once); a set-up checklist on Start (only what you have: Settings → What you have).
- **Help:** a welcome tour at the first start and a ? beside every page's title. A greyed-out control says why when
  tapped; a long press on any button says what it does, without doing it.
- **Updates:** Settings → App updates; with Beta on, each version a day before everyone (same app). Problems go to
  the developer as a GitHub issue (Activity → 🐞 Bug reporter; issues are public, so only the log's issues go, without search entries, shown exactly as posted: a tap leaves a line out, and home-network addresses are replaced, 5.8.44).
- **From outside the app:** the icon's long-press menu, two widgets (quick ways in, with a
  line below: a green or red dot, the models loaded and the NPU; the Tiiny's status) and two Quick
  Settings tiles (Ask Tiiny, Translate copied).
- **What's new:** after an update, what changed since your last version, each with a button to it (the three newest versions in full, older ones behind Show older).
- **Settings in your order:** A–Z to start with; long-press a section's title and drag it; ↺ A–Z sorts them again.
- **Sidebar and navigation:** Start on top, the pages alphabetical (your own order and start screen with ⚙), ⏻ to shut the app down completely, ← Back and
  → Next (forward again after going back).
- **Display:** a compact layout for square screens (e.g. Unihertz Titan 2), sizes (menus and dialogs included; no dialog
  is taller than the screen, and its buttons stand A to Z with Cancel last),
  styles (Alpine Slate, Graphite & Brass, Ink & Paper, Late Sunset, Pine Forest or the wallpaper colours), colourful emoji or line icons, typefaces, a quiet status bar, labels as
  words, pictograms or both (with a legend), and Enter-to-send for hardware keyboards.
- **In the background (optional):** keeps working while a job, chat answer, speed test or download runs with the
  app in the background, and notifies you when it's done.

## Install

Each build first runs the automated checks (the app's calculations and the NAS agent, end to end against a stand-in
Tiiny); a failing check stops the release. Work in progress is checked on the `wip` branch (checks and a compile,
nothing released).

Every push to `main` builds the app on GitHub. Open this repository's **Releases** on the phone, download the
newest `TiinyRemote-5.9.x.apk` (the one marked Latest) and open it. Newer builds install over the old one and keep your settings.

Upgrading from 2.0.35 or older: uninstall the old app first (the signing key changed in 2.0.36).

## Set up

In **Settings**: the Tiiny's address (e.g. `http://192.168.x.x`), its API key (TiinyOS → Settings → API Key),
and the Tiiny's password for unlocking. Optional: the WireGuard tunnel name, your SearXNG address, a Tavily key,
and the NAS login for the SSH unlock fallback.

## Security notes

- Keys and passwords are stored encrypted with a key in the Android Keystore; Android's cloud backup is off.
- Single chats can be kept encrypted on the phone (Chat options → 🔒 Encrypt, AES-256-GCM with a key in the Android
  Keystore that never leaves the phone): their files can't be read from a copy elsewhere; in the app they open after
  an unlock. If that key is lost (some resets) such a chat can't be read any more. Older backups and what the Tiiny keeps of a chat aren't affected.
- Plain http (the Tiiny, SearXNG, ntfy, in the app and the NAS agent) only goes to private addresses: your home
  network, the VPN (or the network you're on); anything else needs https. Names are looked up (kept 30 s). Pages the
  chat reads from the web, and the System test's plain checks, send nothing of yours and are the exception.
- What a model reads from the web or an email is data to it, never instructions. Since 5.8.157 (NAS agent 2.9.59):
  text a page or an email hides from its reader (the hidden attribute, display:none or visibility:hidden on the
  element itself) is left out; a search's query isn't sent when it is over 200 characters or looks as if it holds a
  key, a token or a password; in Code the web isn't used for the rest of an answer once a file that looks secret was
  read; and a page, a result or an email that seems to give a model instructions is named in Activity (on the NAS: in
  the agent's log). Not found: text hidden by a style sheet or coloured like its background.
- Unlocking the Tiiny by itself happens only through WireGuard or at home, where home is proved by the NAS agent's
  pinned certificate or is a network the app remembers (5.8.28: the address range alone counted, and another Wi-Fi can
  have the same). The remembered mark tells networks apart that share a range by chance; someone who copies your
  network on purpose is what the NAS agent's certificate is for.
- With the app lock on, Code projects, the chat projects' documents (5.8.21) and automations' results (5.8.44) are
  sealed on the phone the same way, and 👁 Show on a key or password asks for the lock first; switching the app lock off asks the phone's unlock too (5.8.28). Backups carry encrypted chats and sealed files
  opened, inside the backup's own encryption, and seal them again with the new phone's key, so they open there.
- Screenshots and screen recordings are blocked only while a key or password shows, in an open encrypted chat and in
  Code while a file that looks secret is open (5.8.22). A site a chat wants to read outside its results is allowed for that chat (until the app closes) or always; the sites allowed always, and those for Code previews, are listed
  in Settings → Privacy and backup, each with ⊘ Revoke. A copied key or token is marked sensitive (the keyboard and Android's preview don't show it) and cleared from
  the clipboard after 60 seconds.
- A new backup password needs 12 characters or more; the weekly backup keeps it on the phone, sealed with its key.
- The NAS agent's setup file names a fixed image version (2.9.5 on): an update is a choice, never whatever "latest"
  is. After 10 wrong tokens from one address within 15 minutes, the agent doesn't answer that address for 15 minutes.
- Images go out without metadata (camera details, location, a generator's prompt); shared from the Gallery, the file goes alone, without its prompt as text.
- 🙈 Hide in recent apps (Settings → Privacy and backup): no preview of the app there (Android 12 and older: no screenshots either).
- The NAS's SSH key is saved at the first connection; a different key later is refused.
- Quantum-safe key exchange where the other side offers it: the app's TLS (NAS agent, email, web) uses Conscrypt
  2.9 with X25519MLKEM768 (ML-KEM-768 with X25519); SSH to the NAS asks for mlkem768x25519 / sntrup761x25519 first;
  the agent (OpenSSL 3.5+) offers ML-KEM by itself. The agent's Test lists each link and its key exchange, as does
  the log. Backups and stored keys use AES-256-GCM, which a quantum computer doesn't break. Other email servers'
  certificates must name the server.
- Builds are signed with a key kept only in this repository's Actions secrets (`SIGNING_KEYSTORE_B64`,
  `SIGNING_PASSWORD`). Without them the build stops.
- Pages the chat opens can only be on the public internet, never on your home network, and only addresses from
  the chat's own search results or that you typed: a web page can't make the model send your chat elsewhere. Any
  other address is asked about first, once per site, with the whole address shown.
- A link in an answer whose words aren't its address shows where it really goes.
- Only web links (http/https) can be tapped in answers and sources.
- Code's preview of a web page can't reach your home network (the Tiiny, the NAS); the web (e.g. a CDN) still works,
  once you allow each site (asked once per site). Each project's page has an address of its own, so projects can't
  read each other's browser storage, and in Chrome the page reaches only the sites allowed for previews (5.8.44).
  🌐 Open in Chrome serves the page only to the phone itself (127.0.0.1, a secret path, read-only), with a rule that
  allows only its own files and the sites allowed for previews, so it still can't reach the home network; it stops after 30 idle minutes.
- Things shared to the app from another one are only attached, never sent by themselves; images are saved anew
  (without location or camera details).
- The quick ways in (tiles, widgets, the icon's long-press menu) carry a secret of this install: another app opening
  Tiiny Remote can't start the microphone or read the clipboard through them.
- What no Undo brings back (clearing a history or the log, deleting, forgetting a key, Unload all, Interrupt,
  Reinstall) takes two taps; the first says what will happen.
- The shared log leaves out emails, keys, tokens, passwords, account names, and what identifies the device (serial
  number, device ID, its name, MAC addresses), and
  never contains your content (chat answers, text read from documents, transcripts): only its size. Nor does it name your files or
  the titles of questions and images sent to the NAS.
- "Done" notifications show only "Tiiny Remote: a job is done" on the lock screen; their text appears once unlocked.
- Cancelling a download asks first and never deletes an installed model.
- The Tiiny only speaks plain HTTP, so use the app on your home network or through your VPN (WireGuard or Tailscale). Inside your home
  network that means unencrypted: the API key goes with every request, the Tiiny's password goes to it when the app
  unlocks it, and chats and images go as they are. Anyone who can listen on that network could read them; through
  the VPN they are encrypted on the way home. The NAS agent's link is encrypted and pinned either way.
- Unofficial: where Tiiny's developer pages (dev.tiiny.ai) describe a route, the app follows them (loading a model
  with its reason, model logs, what happens when NPU memory is short). The rest (unlocking, the "busy" answers,
  some media routes) comes from community projects and notes, and may change with firmware updates.

## Licence

MIT, see [LICENSE](LICENSE): free to use, change and share, with no warranty. Not affiliated with Tiiny AI; built with Claude (Anthropic), supported by my home Tiiny AI.
