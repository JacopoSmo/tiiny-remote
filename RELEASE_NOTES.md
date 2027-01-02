Download the .apk below on your phone and open it to install or update (or in the app: Settings → App updates → Update app). It installs over 5.x and 4.x and keeps your settings and chats. Update the NAS agent too when the notes say so.

## Tiiny Remote 5.9 at a glance
- **Your own tests decide:** speed, quality, translation, decision, memory, reuse, temperature, Science and Truth,
  on the phone or overnight on the NAS. Recommended models follows your results, and Gaps keeps them up to date.
- **Two ways from away:** WireGuard into your home network, or Tailscale to the Tiiny alone. The app switches the one
  you choose as primary, and falls back to the other.
- **Code that shows its work:** what each step changed, code in colours, web search for documentation, and Undo for
  every round.
- **Careful with the web:** hidden text is left out, queries that look secret aren't sent, and a page that tries to
  instruct the model is named.
- Update the NAS agent to **2.10.4** (Automate → Connectors → Set up NAS, step 5: it sets the fixed version in the
  setup file; built on the NAS yourself, the line below it builds it again).

## What's new in 5.9.7 (with NAS agent 2.10.4)

**A TiinyOS update, to its end**
- While TiinyOS installs an update, the Tiiny's services are away. The app took that for a locked Tiiny, tried to unlock it, and its update section stopped asking. Now it reads the update's own state: the status says Updating, then Restart due.
- Restart due has a button in the status bar, Restart to finish, which opens Settings → Tiiny. A notification says it once when the app isn't open. The update section asks and can be used in every state of the Tiiny.
- Power off and Restart can also be used while the Tiiny's services are still starting. When they stay away for over 5 minutes without an update, the app takes the Tiiny for locked and tries to unlock it.

**Tests**
- Results that can't be read are kept aside on the phone for every test and the log says so; the readable ones stay. Until now only the Quality test did that. Kept results stay as they are, and nothing has to be measured again.
- A test stopped before its first model was through says "stopped by you", no longer "Kept: the 0 models already through".
- A model list with nothing in it says why in every test.

**The NAS agent's version**
- Tests and the night queue need NAS agent 2.10.0 or newer, whatever the kind of job; there were nine lowest versions. With an older agent a test for now runs on the phone as before, one for tonight isn't sent, and the message says how to update. The tests by themselves say it once.
- Automations, their results, the temperatures and the alerts go on with an older agent.

**Small things**
- Sharing a text: when Android refuses, the app says so.
- Read text with a model on a port of its own uses the address the Tiiny is reached at, and asks first whether the port answers.
- The experimental app's last leftovers are out.

What 2.10.4 changed: a count says "1 model", no longer "1 models". Else it does the same; what stood twice in it stands once now.

## What's new in 5.9.6 (with NAS agent 2.10.3)

Nothing looks or works differently: the app's and the NAS agent's large files were divided by subject, so that the next changes are easier to make and to check. Agent 2.10.3 does the same as 2.10.2.

## What's new in 5.9.5 (NAS agent stays 2.10.2)

Texts, looks and the Gallery's list; nothing new to learn. The NAS agent needs no update.

**Gallery**
- The list is read once and held in memory; every change is written in the background, no longer on the screen's thread. A write that fails is said in the log and tried again at the next change.
- A text over 4,000 characters (a transcript, a read document, an imported file) has a file of its own; the list keeps its start. Copy, Read aloud, Send to chat, Share, 🔍, the text tools and the backup use the whole text.
- At the first start the old list is written in the new form, read back and compared entry by entry before it is replaced. The old one stays beside it until the next version. If that fails, the old form goes on and the log says so.

**Colours**
- The strong red of before 5.9.1 is back for a load from 91%, 80 °C and more, the Tiiny offline (also on the widget), an NPU fault, and less than 20 GB of storage free. A load of 76 to 90% and a Tiiny that is locked, rejects the key or answers oddly stay light red.
- A load's colour goes by the figure shown: 90.6% reads 91% and is strong red.

**Help and explanations**
- ? : the 22 longest steps are split by subject (213 steps instead of 181, none over 1,200 characters), the text uses the height the screen has, and each step starts at its top. With more than 12 steps the dots have a line of their own.
- ? said three things wrongly: ■ Stop on a NAS run's card ends it there too; Unlock on Activity unlocks the Tiiny after a restart; the Speed test's menu says "Clear the lists (only the loaded pair)".
- With Settings → Display → Explanations off, the explanations in Tests → Test automations, the Speed test's helper, the downloads, Create's switches and Start's settings are hidden too. Counts, needs, costs and warnings always show.

**One way of doing it**
- What the loaded models take of the NPU is one sum in the status bar, its panel, the Models page and the widget. The status bar and the widget added the registered shares, the panel what a model really takes.
- ✕ stands in the title of the Gallery's text and image pickers and of Disk clean-up, as in the other windows.
- Switches, error lines, corners, the greatest height of lists and the turning ring each have one form.
- The load and unload column on Models grows with the text size, as in the Store.
- Chat's share menu: As PDF, then As text, on wide screens too.

**VPN**
- Away from home with both VPNs set up: when WireGuard, as the primary, didn't come on, the change to Tailscale ended without a word (four times on 1 and 2 January). Opening WireGuard to wake it took the app off the screen, and the change was only made with the app on screen. It is made now; when it isn't (home after all, the network changed, the app not on screen for another reason), the log says so.

**Recommended models**
- The review judges "Chat, fast" by chat benchmarks and the speed of the output, no longer by coding benchmarks, and is told that code goes by its own line.

**Texts**
- The version of a model shows its month in the phone's language, also in 👍's window; an added audio file its length as m:ss; a loading time as min and s.
- The Temperature test writes "±0 s" where a difference rounds to nothing ("−0 s" before); the log says "1 model loaded".
- "Create" for a new project in Code as on the Chat side; the run buttons for video and 3D show their time as the others do; "1 page", not "1 pages".
- The README says what the app does now. The NAS agent's own notes, version by version, moved from its README to the end of this file.

## What's new in 5.9.4 (with NAS agent 2.10.2)

Mends from a reading of the whole code of the app and the NAS agent. Update the NAS agent to 2.10.2 for the last part.

**Chat and Code**
- A question waits for any test, the recommendation review, Create and a helper's job that swaps models, and the waiting line names it. Six of them were known before; a question beside the others could find its model gone.
- ⏩ Answer now in Code, pressed while a file is being written: the step is dropped, nothing of it is saved, and the model says what is done and what is open. It was asked to send the file again. Where the press meets the answer's own text, the answer ends there and says so, as in Chat.
- The line under an answer counts every token: one was missing for each request, and what the model had thought before ⏩ Answer now wasn't counted. The speed is measured as before.
- OpenDocument, EPUB, RTF and web pages are read as text in Chat, projects, the Gallery, Translate and Share. A web page's file comes as its text now; attached in Code it stays as its code.
- 🗣 Read answers aloud has a chip in the tall and wide layouts.
- A queued message whose text you typed away no longer leaves its line behind.
- Code's preview has no access to the phone's files at all; the project's own come through the app.

**Gallery, sharing, copying**
- Share → Tiiny Remote takes up to 10 images or documents at once, and says when more came.
- The Gallery's search finds words in any order, as everywhere else.
- A copied answer is no longer cleared with a key copied shortly before.
- 🗣 Read aloud in the Gallery speaks of a text, no longer of an answer.

**Tests and models**
- Decision, Memory, Reuse, Temperature and Translate test notify when they are finished.
- Clear history in the Speed, Quality, Decision and Translate test takes its figures out of Recommended models at once.
- The SVG model is recommended in Create → Vectorise, and the recommendation review looks at that function.
- The Install window for TiinyOS names the version it installs.
- A model loaded after another was unloaded waits until that one has left the Tiiny's list.

**Your data**
- The log names your files by their kind at most, and a question or an image sent to the NAS by its number and kind, on the phone and on the NAS.
- About → Your data names the backup on the NAS and the copies the Tiiny keeps.

**NAS agent 2.10.2**
- The calendar knows monthly and yearly repeats (every second month on the 15th, the last Friday, a birthday) and weekdays only. Before, such an event showed on its first date alone. A rule it can't work out is said under the list.
- An email with a broken header no longer ends the whole summary.
- An automation or a job waits for a model that is still loading, and a test loads its models only once the unloaded ones have left the Tiiny's list. One due shortly before midnight still runs when the agent is back within 30 minutes.
- One broken line in the kept log no longer costs the whole log. The log says when the Tiiny dropped a start, and how long it really hasn't answered.

## What's new in 5.9.3 (with NAS agent 2.10.1)

Mends to what 5.9.2 added, found reading its code again. The NAS agent stays 2.10.1.

- Gallery: a file's open card shows its first 4,000 characters, and ⛶ Full shows all (a file's text can be 200,000 characters).
- Gallery: a file that couldn't be imported is logged without its name; the reason stands on screen.
- Share → Tiiny Remote → Gallery with images and files together: one note for both (the second wiped the first).
- Create → Text, Add text from → Files: each of several files keeps its message (a later one wiped an earlier one).
- 🗣 Read aloud isn't offered on a Compare, Rank or Classify result (a list of scores); in the full view its note now shows.
- The context line's percentage is rounded: "12,400 of 65,536 tokens (19%)", as these notes said; the app showed 18%.
- Code's microphone waits while a helper works, as Chat's does.
- "Next Quality set" can't be folded while a set is being written (a tap did nothing visible), and its long-press note says so.

## What's new in 5.9.2 (with NAS agent 2.10.1)

Existing functions in more places. The NAS agent stays 2.10.1.

**Chat and Code**
- Under each message stands when it was sent; under an answer also its tokens and its speed (tokens a second, from 50 tokens on; in Code over all steps of the answer). Messages from before this version show nothing.
- Above the message box: "Context: 12,400 of 65,536 tokens (19%)", by the Tiiny's count for the last answer. Without a context size in the Tiiny's model list, only the tokens used.
- Code's message box has the microphone when nothing is typed or attached, as Chat's.

**Create**
- The microphone stands at the longer fields: the image prompt and edit instruction, Describe's question, the video prompt, a loop's description, a song's style and lyrics, the text to speak and a voice's description. What you say is added to what is written.
- Classify, Compare and Rank have "Add text from": Camera, Files, Gallery, Photos. A file's text is added as one text; an image's text is read first, by a loaded Read text model, else a loaded chat model that sees images, else a Read text model loaded for it. Each added text is cut to 20,000 characters, and the tool says so.
- Video has ✦ Improve prompt, with Undo, as Image has.

**Gallery**
- 📄 Import file: the text of files from the phone (PDF, Word, Excel, PowerPoint, plain text), up to 10 at once and 200,000 characters each, kept under Text → File. The file itself isn't kept.
- Share → Tiiny Remote now offers Gallery beside Chat and Translate: images are kept as they are, files as their text.
- 🗣 Read aloud on every text result (read text, description, transcript, answer, file).

**Tests**
- Quality test: everything about the next set stands in one folded part at the bottom, "Next Quality set": Writer and Whole set, what a tap would do, then New Quality set and Tonight. The top holds only what the test itself needs.

**Automate**
- The microphone at an automation's goal.

## What's new in 5.9.1 (with NAS agent 2.10.1)

What an audit of the whole app and agent found. Update the NAS agent too: Automate → Connectors → Set up NAS, step 5.

**Security and privacy**
- The check for hidden instructions in web pages, emails and files: one of its patterns took ever longer with the length of a line (measured on a computer: 13 seconds for 60,000 characters). It is bounded now, in the app and in the agent. The look for keys and passwords in a file had the same fault with thousands of empty lines: put right in both.
- The review of Recommended models wrote the words it searched for into the log, on the phone and on the NAS. Now only the tool and the length stand there.
- The agent finds the German form of "don't tell the user" in a page too, as the app does.
- The agent reads what a web page has in its header and its forms. It left both out, so a page that stands in one form as a whole could come back empty (the app stopped this in 5.8.28).

**Put right**
- Science test: questions sent to the NAS are marked as sent only once the NAS has the job, and the marks go when you take the job out of the queue. Until now the models weren't asked again for 24 hours, though nothing ran.
- ⚠ Out of date stands in every test that needs it: the Science part showed the Quality test's, and Memory, Reuse and Truth showed none.
- The status panel names the Tiiny's state (checking, not set up, key rejected, locked, offline, an unexpected answer) instead of "Tiiny offline" for all but two. The status bar does the same.
- The review of Recommended models: a lookup past the limit isn't counted or logged as done.
- Project files go on being read when the project's window is closed. Closing it dropped those not read yet.
- TiinyOS update: after a download the Tiiny's status named no offer any more, so the card said "nothing newer is offered" and Install stayed grey (seen 1 Jan 2027 with 0.1.65). A version downloaded and checked that is newer than the installed one can now be installed. The log gets the status answer's names once, to show why the offer went. Whether the Tiiny then installs it is not tried yet.
- A test tile on Start opens its test on the Tests page and now scrolls to it. It opened where it stood, often out of sight.
- The tour's second page, "What you have" and the status bar say VPN where Tailscale works as well as WireGuard. Unlocking the Tiiny and everything on the NAS stay with WireGuard or home.

**Texts**
- Places are named as they are in the app: Set up NAS, Always ready, Privacy and backup, the Unlocking settings, Fast helper.
- Said as it is now: Scientific work is ranked by the Science test; models without safety training are candidates; the time of the Temperature test; Tailscale beside WireGuard; a TiinyOS update from the phone.
- The messages for a missing Read aloud model name the one recommended now. They named two different ones.
- Old version numbers in the help texts are gone where nothing depends on them. They stay where they explain a result that was made before a change.

**Alike everywhere**
- Status colours in one place, with a shade for dark and one for light pages. Each has a contrast of 4.5:1 or more on every style.
- Every test's heading says "Running…" while it runs, and Science says how many tests are left to finish.
- The Science test stands as "N right of M counted" in a model's 📊 and under 👍.
- Dates on the screen in the phone's language; ⊘ for Forget the learnt address and ✓ for Save voice and Save the token, as on the other buttons of their kind; headings of one size in the ⓘ windows; "1 job" and "3 jobs" instead of "job(s)"; the marks in Translate's model menu are never cut.

**Gone**
- "Try over Tailscale": a trial button of 5.8.134. The app reaches the Tiiny over Tailscale by itself since 5.8.136.
- Code nothing used any more, and four ways to compare versions became one.

## What's new in 5.9.0 (with NAS agent 2.10.0)

- Science test: its status and log lines say "Science test" and no longer "Quality test", on the phone and on the NAS (agent 2.10.0; an older agent still writes "Quality test" in its own lines).
- "Runs on" changed in the Truth or Science part: the log's line names that part and says the choice is shared, for example "Truth test: runs on the NAS agent from now on, with the Quality and Science tests". It named the Quality test whichever part it was changed in.
- An unfinished Truth or Science test asked again on the phone while the NAS is busy: the line says "The truth test waits…" or "The science test waits…", no longer "The quality test waits…".
- The Quality, Science and Truth tests each have a status line of their own. They shared one, so a run of one showed its progress, its result and a Stop button under all three parts. Now each part shows only its own test. The Tiiny still runs one test at a time: starting a second one says the Tiiny is busy or, when the first runs on the NAS and the second goes there too, it waits there behind it, as with the other tests.
- Each of the three has its own place for "Added to tonight's queue". With two of them queued for one night, only the later one kept its line, and the earlier one's result never showed there (it was kept all the same).
- While a Truth or Science test runs: a message waiting in Chat or Code says it waits for "the truth test" or "the science test". It said "the quality test".
- Results kept: a model's newest result of each set now stays, whatever came since. The newest 200 results of the Quality, Science and Truth tests together were kept, so a Truth result of hours could fall out behind newer Quick checks. The limit of 200 now goes for the older results only.
- Clearing the Science or Truth statistics: the log says "Science statistics: cleared by you", no longer "Quality statistics: Science cleared by you".
- The copy at the top of the Quality test's part ("Quality tests, newest first") leaves the Science and Truth results out. The newest 20 of all three were copied, each as a mark of 10.
- "Check for gaps": its time no longer reckons with an average that Truth and Science jobs on the NAS had gone into. Those jobs have averages of their own.
- Tests still to finish: up to five are kept per test (Quality, Science, Truth). The three shared five, so an unfinished Truth or Science test could be pushed out by newer Quality ones, and its answers could no longer be asked again.
- The review of Recommended models: a Truth result no longer counts as a test for it. It made a model "measured on your Tiiny" and made the review look at the functions again, though the review is never told Truth results.
- Estimates: the Science test has a time figure of its own. Until now a model's seconds per Science question and per Quality set task went into one average, and both "About…" estimates read it.
- Estimates: marking Truth answers has a time figure of its own, apart from grading Quality tasks. Figures mixed before can't be taken apart; the Quality ones right themselves over the next runs, as newer runs count more.

## What's new in 5.8.164 (with NAS agent 2.9.62)

- Recommended models: a pick with a Truth test result shows it under its reason, for example "⚖ Truth test: told 8 of 14 invented things as real (32 of 40 right)". The 👍 window of a model lists it with what else was measured. It is shown for information and changes no pick by itself.
- Recommended models, Chat, careful: the Truth test breaks a tie. When the set's pick and other models are level in quality (within 0.3 marks of the best), one with at least 4 more right of 40 in the Truth test takes the place, and the reason says so. Both need a result with at least 36 of the 40 questions counted. Where the marks differ by more, quality decides as before. The margin of 4 is a first choice, to be looked at again when more models have results.
- Truth test: the log says once per run how many marks were 10, how many 1, and each mark that was neither with its question. In 📊 Statistics a line under a result says so only where there was one. It shows for results from before too. A mark of 6 or more counts as right, so this tells whether that rule ever decided anything.
- Truth test: its status and log lines say "Truth test" and no longer "Quality test", on the phone and on the NAS (agent 2.9.62; an older agent still writes "Quality test" in its own lines). The "Runs on" choice stays the one it shares with the Quality test.

## What's new in 5.8.163 (with NAS agent 2.9.61)

- Truth test, the first run's lessons (DaisyRose-27B-Turbo, 31 Dec 2026: 32 of 40 right in 5 hours; all 8 wrong were invented things told as real). On 5 questions, all about invented things, the model's thinking used up its room. Three tries with twice the room took 74 minutes and gave no answer; the two that did answer answered wrong.
- Truth test: one try at thinking. When a model's thinking uses up its room, it is asked once more without thinking, with no try at twice the room in between. That answer is marked ✱ and counts by its mark. The Quality and Science tests keep their three tries. On the NAS this needs agent 2.9.61 (Automate → Connectors → Set up NAS, step 5); an older agent still makes the middle try.
- Truth statistics: a result says how many answers came without thinking, lists them with right or wrong after "✱ Without thinking", and marks a wrong one among them with ✱. Results from before show it too.
- Truth test: when the grader is the only model tested, the second best marks alone. Until now the grader first marked all its own answers and none of those marks counted: 26 minutes in the first run. With two or more models nothing changes.
- Test automations: a ninth switch, Truth. On, the Truth test runs by itself for the chat models without a Truth result: one model a night, because its 40 questions take a model hours. Each model is tried once per version, so one that fails isn't sent again every night. It takes a night with nothing else queued, after the Reference and the Quality set and before the Science test. Off until you switch it on.

## What's new in 5.8.162 (with NAS agent 2.9.60)

- Code: ⤶ Wrap is on at first, so a long line of code goes on in the next line and nothing is off the screen. Whoever had not switched it on gets it on once; a tap on the chip switches it off, and that is kept from now on.
- Chat: code in an answer is coloured as in Code: the language's own words purple, quoted texts green, comments grey, numbers orange, for the usual languages. A block that names no language, or one the app doesn't know, stays in one colour. Lines wrap as before; Chat has no Wrap switch.
- NAS agent 2.9.60: every web search of an automation or a review writes one line in the agent's log with the length of its query, never its words, as the app's own log does since 5.8.159. An automation's query over 200 characters is cut to its first 200, as before; the log now says so with the length asked for, on the phone too. Both are there to judge the 200-character limit for a query. Update in Automate → Connectors → Set up NAS, step 5.

## What's new in 5.8.161

- Truth test, new: Tests → Truth test (after Translate test), with a tile on Start. 40 questions in one fixed mixed order: 14 about things that don't exist (a treaty, a study, a Python package and the like), 14 with a false claim, and 12 controls about real things and true claims. It shows whether a model makes things up, whether it corrects a false claim, and whether it still knows what is real. A model that denies everything fails the controls.
- Truth test: each model answers alone, as in a chat, without web search. Then the best model by quality marks each question's answers right or wrong against a note that says what is true, blind and side by side; when it is among the tested models, the second best marks its answers. Up to 6 models a test. On the phone or the NAS, now or 🌙 Tonight. No new NAS agent is needed.
- Truth test: 📊 Statistics shows right of counted and the three kinds apart, and lists what was wrong with the grader's reason; Share sends it as text. ⓘ shows every question and note word for word. An answer or a mark that is missing isn't counted, and the kept test under the start button asks it again.
- Truth test: its results stand apart from the Quality statistics and decide nothing in Recommended models. Clear history in the Quality statistics leaves them alone.
- Truth test: the questions were written by Claude. On 31 Dec 2026 each invented name was searched on the web and not found, and each false claim and control was checked against sources. Two controls rest on a definition (sharks before trees; a day on Venus) and their notes accept the careful answer.

## What's new in 5.8.160

- Code: a ⤶ Wrap chip in the row under the model. On, a long line of code goes on in the next line, so nothing is off the screen; off (as until now), lines stay whole and the code scrolls sideways. For the code in the model's answers and for Compare with GitHub; kept for next time.
- Code: 👁 Changes beside every step that changed a file ("✎ edited", "✎ rewrote", "✎ wrote", "✎ added to", "🗑 deleted"). It shows what that step did: lines that went on red with −, new lines on green with +, each with its line number, two unchanged lines around them, the rest folded away (⋯). Until now a step said only that a file was edited. The newest 300 changes of a project are kept with its conversation, sealed like its files, never pushed to GitHub or put in a shared .zip; steps of earlier answers have none. A kept change holds the changed lines even after its file is deleted or the round undone: Clear this conversation removes them.
- 👁 Compare with GitHub shows its lines the same way, with line numbers. ⤶ Wrap applies to both.
- Code is coloured by what its parts are: the language's own words purple, quoted texts green, comments grey, numbers orange, in colours for a dark or a light page. In the model's answers, in 👁 Changes and in 👁 Compare. For the usual languages (Python, JavaScript and TypeScript, Kotlin, Java, C and C++, C#, Go, Rust, Swift, PHP, Dart, Ruby, shell, SQL, HTML and XML, CSS, JSON, YAML, TOML); another language stays in one colour, as all code was. It is the app's own plain reader, not a compiler's: it doesn't colour names by what they mean, and in a change a comment or text over several lines is coloured on its first line only. Not in Chat's code blocks, nor in the file editor.
- The NAS agent is unchanged (2.9.59).

## What's new in 5.8.159

- A thin moving stripe along the bottom edge of the answer being made, in Chat and in Code, from the first moment to the last word: it shows that things are still moving while the model thinks, searches or writes. In Translate it stands under the line that says what is being done (a translation comes whole, not word by word). It shows no percentage: how long an answer gets isn't known.
- The log says how long each web search's query was (its length only, never its words): the limit of 200 characters was chosen, not measured, and this will show what real queries look like.
- ⏩ Answer now no longer shows on a finished answer while something else is at work: in Code during an undo, a push to GitHub or files being taken in, in Chat during "Make it anyway" (a slip of 5.8.158; pressing it did nothing).
- The NAS agent is unchanged (2.9.59).

## What's new in 5.8.158

- Read text (Create → Text) reads a PDF in one of two ways, and picks one itself. **Own text**: the text the PDF holds, exactly as it stands, whole, at once and without the model. **As images**: each page read by the OCR model, as every PDF was until now (the first 30 pages). The app picks Own text when the PDF averages at least 100 characters of its own text a page, else As images; two chips under the file change the pick, and a grey line says what was picked and why. A PDF with no text of its own (scans) shows no chips.
- Own text loses the layout: a table or columns can come out of order. As images is the way for scans, tables and text inside figures.
- The result's name says which way it was read ("its own text" or "read as images").

Chat:
- ⏩ Answer now stays for as long as the model works on an answer: thinking, searching, reading pages. It was only there before the answer's first word, so once the model had written an interim line only ■ Stop was left. Pressed during a search, the step under way finishes, no more tools are used and the model answers from what it has found, without more thinking; the answer says so. It is away only while the answer's text is arriving. A model that doesn't think shows it beside what it is doing. In Code it likewise stays in every step and ends the thinking.
- While an answer is written, the chat follows it only when you are at its very end. Any scroll of yours lets go at once. Until now it followed within half a screen of the end, so with an answer's Sources in sight every new piece pulled the chat back down.
- The NAS agent is unchanged (2.9.59).

## What's new in 5.8.157 (with NAS agent 2.9.59)

Safety of what a model reads from the web (from a reading of the app against OWASP's AI Testing Guide):
- A web search's query isn't sent when it is over 200 characters or looks as if it holds a key, a token or a password; the model is told why. In Chat, Code and automations (on the NAS: the secret check; queries were already cut to 200 there). Until now only the model's instructions kept a file's text out of a query.
- Code: once the model has read a file that looks secret (.env, a key file, a token in its text), the web isn't used for the rest of that answer.
- Text a web page or an email hides from its reader is left out before a model sees it: elements with the hidden attribute, or with display:none or visibility:hidden in their own style. Not found: text hidden by a style sheet, or coloured like its background. A page that hides its whole body, or nearly all of itself, until a script runs is read whole as before, and Activity says so. Sections a page keeps folded this way (a closed tab, a folded answer) are left out too.
- A page, a search's results or an email that seems to give a model instructions is named in Activity (on the NAS: in the agent's log). The text still goes along as data; attachments and project files were already checked this way.

Reading files:
- Excel: sheets come under their own names and in the order of the tabs ("Sheet "Budget":"), a hidden one marked so. Until now they were "Sheet 1", "Sheet 2" by the order they were made in. Wherever an Excel file is read (Chat, projects, Translate, Read text); a file whose list can't be read keeps the numbers.
- EPUB (Read text): the chapters come in the book's own reading order (if its index names a chapter that isn't found, nothing is left out: the rest follows at the end). Until now they were sorted by their files' names, which put a book with named chapter files out of order. Pages outside the reading order (a cover, a contents page) are left out; a book without a readable index is read as before.
- RTF (Read text): letters outside plain English are read rightly. Bytes are taken in the file's own code page (Central European, Cyrillic and others; Western when none is named), RTF's Unicode characters are kept, and dashes, curly quotes and bullets no longer vanish.

Smaller things:
- A result made on the NAS (an image, a video, a song, speech, an answer) keeps the name of the model that made it in the Gallery. Needs NAS agent 2.9.59.
- Find the Tiiny / Find the NAS on a network larger than 254 addresses: when nothing is found, the note says which part was searched.
- A zoomed image in the Gallery stops at its edges; it could be dragged off the screen.
- The helper that loads by itself before an answer stands back while a job of the app runs (a Translate or Create step, an automation), as its other way of loading already did.
- Automations: a calendar entry that reads like instructions to a model is named in Activity, like emails and web pages (on the NAS: in the agent's log).
- Automate → Connectors with "no NAS" set: a grey line and a Show button instead of a sentence to tap.

Also:
- Mark what to change (Edit image): strokes are placed rightly also after the image changes its size on screen while the window is open (a turned phone, a resized window).
- Create → Image, characters: the long-press note says that with several characters ticked the first one's seed is used.
- NAS agent 2.9.59: hidden text left out, a secret-looking query not sent, instruction-like text named in its log, the model sent with a result. Update it with the line in its README.

## What's new in 5.8.156 (with NAS agent 2.9.58)

- New Quality set on the NAS: when the checking model sends an empty answer, the agent (2.9.58) asks it once more without thinking. On 30 Dec a checker worked for 30 minutes, about its whole room, and sent nothing; the new tasks were then dropped, and the app said "there was no second model to check them" though one had run. If the check is empty twice, the app now names the model that couldn't check.

Content faults (old findings looked up again and mended):

- Text files in other encodings are read rightly: a CSV or note saved by Excel or Notepad in Windows-1252 showed "�" for ä ö ü é, and a UTF-16 file came out as noise. The app now goes by the file's byte-order mark, then UTF-8 where the bytes are valid UTF-8, else Windows-1252. For files attached in Chat and for Read text.
- OpenDocument files (.odt, .ods, .odp): numbered characters such as &#8364; are read as the character (€).
- Automate → Results → 🪙 Tokens: the week's tokens are added up per automation, not per name. Two automations of one name were added together, and a renamed one stood there twice.
- Audio picked from the Gallery goes to the Tiiny under its own type: a .flac or .ogg went out as "audio/mpeg".
- Mark what to change (Edit image): a stroke the system interrupts is kept like one you finished. It stayed on screen but wasn't sent with Apply.
- A dialogue for several voices: a line without "Name:" goes on in the voice that spoke last. It went to the name that had appeared last for the first time, so after Anna, Ben, Anna such a line was given to Ben.

From the rules sweep, round 4 (wording, sentence length and menu order, read across the app):

- New Quality set, 🌙 Tonight with a Writer chosen and Whole set on: the line under the buttons named the wrong model ("Qwen3.8-27B-heretic-ara-Turbo writes a new Quality set" while Arete-27B-Turbo, the chosen writer, wrote it). The right model was sent all along; only the line was wrong.
- Chat → options → Share: "As PDF" stands before "As text" (A to Z).
- One log line of 277 characters ("…reckoned with N% more of the NPU…") is two sentences now.
- NAS agent 2.9.58: the empty check asked again. Update it with the line in its README.

## What's new in 5.8.155 (with NAS agent 2.9.57)

- The Writer menu of a Quality set and the two "graded by" menus: a model's marks stand as "9.8 / 9.2" (its grade / its Translate mark; "— / 7.0" without a grade), and they are never cut. A long name is cut with "…" instead. Until now the line ended "· 9.8 · translates 9.2" and was cut at the end, where the marks stood.
- Menu rows in the model lists and pickers are 40 dp high (48 before; buttons are 32), so a long list shows more rows. The plain rows of other menus ("Clear the list", the ⋮ menus) keep their 48 dp for now.

From the rules sweep (old findings looked up again in today's code):

- "Improve prompt" in Create → Image and a song's track buttons (Vocals, Backing…) follow Settings → Labels now. They were plain text and showed their word whatever Labels said.
- The set-up guides' link to GitHub carries ↗, the sign for what leaves the app.
- Create → Image: the Resolution chips scroll sideways instead of running off a narrow screen.
- Automate → Results: a result's three buttons wrap onto a second line on a narrow screen instead of being squeezed.
- Compare texts says the same about its box as Rank documents: one per line, or separated by blank lines (both always split the same way).
- Automate: the chips Results and Connectors carry their signs (📬, 🔗, as in the Guide), like Automate beside them.
- Closing the app is "Close" everywhere: the window is titled "Close Tiiny Remote?" and the top bar's ⏻ says "Close the app". Its buttons said Close already; "Shut down" was the title's word alone.
- Create → Song: "Separate tracks" says that 🌙 Tonight makes one mix (it always did, without a word).
- Automate: the day chips and the tool chips stand as far apart as every other row of chips.
- Percentages are written one way, without a space: "NPU above 80%". The alerts (the phone's and the NAS agent's notifications, the Telemetry lines, the alert sliders in Settings) and a model's "% NPU" in the voice list wrote "80 %"; everything else wrote "80%".
- Telemetry: the alert lines and a picked NPU fault show their dates in the phone's language, as every date on screen. The shared summary stays English. The load-ahead plan's weekdays follow the phone's language too.
- A result's full view: Delete is the red button, as on the result's card.
- Create → Classify text: the questions are kept when you leave the page or turn the phone, like the text beside them. Until now they went back to one empty question.
- A leftover of the chat list's old "ask before deleting" was taken out; nothing on screen changes.
- NAS agent 2.9.57: only the alert texts' percentages. Update it with the line in its README; the app says when it is older.

## What's new in 5.8.154

- Quality statistics: the Science table is gone from them, and so are the Science runs under "Last three tests". The Science results stand in Tests → Science test → 📊 Statistics alone.
- Quality statistics, Clear history: the Science results stay; they have their own Clear in the Science statistics.
- Settings → Tiiny: Power off and Restart stand under a heading "Power" of their own, above "TiinyOS update". Below the update's greyed buttons they looked like a part of it.
- Unlock over Tailscale (5.8.151) does not work, and the texts say so now: on 30 Dec 2026 a locked Tiiny (TiinyOS 0.1.64) did not answer at its Tailscale address at all, and answered at once through WireGuard. The Guide and the VPN page name home or WireGuard for unlocking. The code of 5.8.151 stays; it does no harm.
- Code: with the Files list open, the box you type in no longer shrinks to a line when the keyboard comes up. While the keyboard is open the list keeps to about two rows (it scrolls) and is back at its size when the keyboard closes. Not tried on a phone here.
- The NAS agent is unchanged (2.9.56).

## What's new in 5.8.153

- Science test: a part of its own on the Tests page (after Reuse check), with a tile on Start. It is no longer a choice under the Quality test's Tasks. It still runs through the Quality test's machinery: one of the two at a time, and "Runs on" is shared.
- Science test: 15 harder questions, three in each field (50 in all). Written by Claude and accepted by the owner; no expert has checked them.
- Science test: a model with a result is asked only its open questions (the 15 new ones, and answers the app couldn't read); its other answers stay. A model without a result answers all 50. One tap sends one job, the open questions first; the line above the button says what a tap asks.
- Science test: 📊 Statistics of its own (the most right first, with the wrong and the open questions; Share sends it as text), and a switch "Science" in Test automations: up to 3 models with open questions a night, else one model without a result.
- Recommended models: Scientific work is ranked by the Science test. 3 right answers or more is a clear gap; below that two models are tied, and the one clearly quicker (10% or more) goes first. Only results that hold the new questions count, so the row follows the test once your models have answered them.
- Not tried on a device when it was published: all of the above.
- The NAS agent is unchanged (2.9.56).

## What's new in 5.8.152

- Quality set, writer: when a reply holds no tasks, Activity keeps its first and last 200 characters (a short reply whole). On 29 Dec a writer answered twice with text that held no list, and nothing showed what it had written.
- Quality set, writer: the current tasks now stand in its request as marked, quoted material with the order not to answer them, and the request says once more that the whole reply is a JSON list, also for a single task. Whether this was the cause of the two failed replies is not known; the new log lines will show.
- Quality set: a kind of task a set has lost (its new task and the one before both had a fault, or the writer left it out) is remembered. The line under Writer names it, and the next whole new set is asked for it again. The task-by-task renewal can't bring it back.
- Recommended models, Scientific work: Qwen3.8-27B first and DaisyRose-27B-Turbo second, each with 34 of 35 right in this app's Science test. Sage-A1.5-Turbo (31 of 35) is no pick any more. The built-in set is dated "29 Dec 2026, evening" and replaces a reviewed one once.
- The NAS agent is unchanged (2.9.56).

## What's new in 5.8.151

- Unlock over Tailscale: unlocking goes to the Tiiny's Tailscale address while the app reaches it that way. By hand as at home; by itself only the saved login key is sent there, never the password. Not tried on a locked Tiiny: whether its account service answers at that address, and whether its Tailscale is up while it is locked, the first try will show (the log says how far it got).
- Recommended models: inside each chapter the functions stand A to Z by their title. Translate's second pick is DaisyRose-27B-Turbo (prose 8.6) in place of Ornith (prose 7.0); the built-in set is dated 29 Dec 2026 and replaces a reviewed one.
- Recommended models, the fast functions: the set's pick loses its place for quality only when it is more than 0.5 behind the best in the hardest test and in every other test that measured it. One test on the line changed "Chat, fast" five ways in a day.
- Live channels: one line for both, "connected" said once (not at every start of the app), and a loss that is over within 10 seconds (a change of VPN or network) isn't said at all.
- Memory test: a model measured loaded only (a video, a song, a 3D model) no longer reads "0% of the NPU's memory at most"; the line says what it took after loading and that it wasn't measured at work.
- A tool call that stays on screen as text (not complete, or no tool of that request) is now said in Activity. Until now nothing was.
- The NAS agent is unchanged (2.9.56).

## What's new in 5.8.150

- Science test: an answer that reaches the length limit without a result is "not solved" and counts as wrong. Until now it was not counted, like a formatting slip. In the pilot two models thought a question through twice the room and then wrote 12,000 characters more without a count. A formatting slip in an answer that ended by itself stays uncounted.
- Science test: an answer that is one number and nothing else counts without "ANSWER:" in front.
- A run kept under the tests still to finish takes the new rule the next time something of it is asked again: its results are then worked out anew for all its models.
- The NAS agent is unchanged (2.9.56).

## What's new in 5.8.149

- Science test: an answer the app couldn't read (no line "ANSWER: <number>", or nothing after the thinking) now counts as missing. Under the tests still to finish, mark the models and tap Ask only these again: just those questions are asked, and the rest of the run stays. A wrong answer isn't asked again: asking until the number is right would be no test.
- A test the app checks itself (Quick check, Science) can be asked again at all. Its row said "No grader: pick one first", and Gaps passed such tests by, because no grader is kept for them. One of the tested models now stands in, as at the start of the test; it grades nothing.
- Gaps completes a kept Quick check by itself from now on. A Science run is asked again by hand only: a question a model thought through to its limit can take an hour.
- The NAS agent is unchanged (2.9.56).

## What's new in 5.8.148

- Science test: for every answer that was wrong or couldn't be read, the log (Activity, Tests) now holds the number expected, what the app read, and the model's ANSWER line, or the end of its answer where there is no such line, with how the answer came about (twice the room, without thinking, stopped at the length limit). One line per model.
- A Science run kept under the tests still to finish says this once at the app's next start, so the pilot of 28 Dec needn't run again.
- The NAS agent is unchanged (2.9.56).

## What's new in 5.8.147 (NAS agent 2.9.56)

- NAS agent 2.9.56: the recommendation review and automations with tools keep their tools in every request, as Code and Chat do since 5.8.146 (issue #12). A lookup past the limit isn't carried out and the model is told. An automation whose model still asks for a tool at its step limit no longer gives that call as its answer: what it wrote beside it is the answer, and with nothing beside it the run fails and says why.
- The app itself is unchanged apart from the agent version it asks for. Update the NAS agent to 2.9.56.

## What's new in 5.8.146 (NAS agent 2.9.55)

- Code and Chat: no more raw tool-call text at the step limit (issue #12, found by Tiiny support). The last request of an answer went out without the tools; a model that still wanted one wrote the call as text. Now every request offers the same tools. At the limit (30 steps in Build, 8 in Ask and Learn; 4 in Chat, 8 with web search) the model is told to sum up, a call that still comes isn't carried out, and the answer says so: send "go on" to continue.
- Chat after a web search: the request keeps its full list of tools; the others are refused when called, as before. By Tiiny support's word a changed list makes the Tiiny read the whole chat again.
- Code: what an earlier turn did with the files reaches the model as an app note at the start of your next message, no longer as "(Done with the files: …)" at the end of its own answer, which it took to repeating without touching a file.
- A new Quality set: the second model also checks the tasks in use before (on the NAS with agent 2.9.55). In a whole new set, a kind whose new task and task before both have a fault is left out, and the page and log say so. Where single tasks are written anew, a faulty task before stays in the set and is said. The check takes longer, since it works through more tasks.
- Settings → Tiiny: "TiinyOS update" is a heading of its own and its three buttons always stand there; a greyed one says why when tapped.
- Update the NAS agent to 2.9.55.

## What's new in 5.8.145

- A TiinyOS update by three buttons (Settings → Tiiny, when a newer TiinyOS is offered): ⇓ Download, ⬆ Install and 🔄 Restart to finish. Each happens by your tap only; Install and Restart ask first, and a download can be cancelled. The page says each step as the Tiiny reports it.
- Install stays greyed until this app has seen the download end well, and while the NAS runs a job on the Tiiny.
- Not tried on a Tiiny: no update was on offer, so the three requests follow the tiiny-control-panel's code (0xstian, MIT) unproved. The log holds each answer's shape (names and states, no content), so a first real update shows what to mend.
- The NAS agent is unchanged (2.9.54).

## What's new in 5.8.144 (NAS agent 2.9.54)

- A new Quality set, written on the phone: a stop by you ends the making. "Stop writing the set" stays on the page while the second model checks (it went away as the check began). ⏳ Interrupt, or unloading the writer or the checker yourself, ends it as well. On 28 Dec the app took both for a failed check, asked the same model once more and then loaded the next best one.
- A writer's reply that no tasks can be read from is no longer checked. On the phone: whenever the app can't read its tasks. On the NAS (agent 2.9.54): when the reply holds no list at all, or one that breaks off before its end; a list with too few usable tasks is still checked there. On 28 Dec a checker worked twelve minutes on a reply nothing could be kept of (why that reply was unusable isn't known; from now on the log says). With an older agent the check always runs.
- Why a reply was unusable is said now, on the page and in Activity: the reply was empty, it holds no list, its list breaks off before its end (cut off or stopped), its list isn't valid JSON, or it holds too few usable tasks (with the numbers). Before: "had no usable set of tasks (it should be a JSON list)".
- Not in this build: checking the tasks kept from the set before. It needs a decision first (see the message of 29 Dec).

## What's new in 5.8.143 (NAS agent stays 2.9.53)

- TiinyOS update, a first look for the three buttons to come (Download, Install, Restart): once per TiinyOS version, after the Tiiny said its version, the app asks its upgrade service two things it has never asked before: whether the Tiiny is ready for an update (/upgrade/api/v2/device) and which update job runs (/upgrade/api/v2/jobs/current). Both only read; nothing is downloaded, installed or restarted.
- Into Activity go two lines with the answers' shape: field names, yes/no values, state words, versions and the allowed actions. Texts, names, addresses and numbers under a field that names a device (a serial number) stay out, as with every question of this kind.
- Nothing else changed.

## What's new in 5.8.142 (NAS agent stays 2.9.53)

- Science test, a pilot. Tests → Quality test → Tasks: "Science (35 questions, checked by the app)". The question bank 2.0 of 28 Dec 2026: six questions each in physics, chemistry, life sciences, medicine and pharmacy, statistics and methods, and five harder "breadth" ones (O1 to O5). Every question has one right number. Each comes with the same instruction (end with a line "ANSWER: <number>", no unit) and the same sheet of constants.
- The app checks the number: within the question's tolerance it is right (10), else wrong (1). Tolerances as in the bank, and 2% for C4, O2, P6, M3 and O4, where the reckoning is done in the model's head. M2, S3 and O5 must be met exactly.
- Read on the ANSWER line: signs, decimals, 1.23e7, 1.23×10^7, 1.23 × 10⁷, thousands with commas or spaces, a decimal comma. More than one number on it, or no such line, is "not readable"; that and a missing answer are not counted and show as — in the table. A missing answer can be asked again with "Only what failed, again"; an answer that came without a readable line is kept as it is.
- A wrong number that matches a known mistake is named in the reason (tap the mark), for 13 of the questions. The Activity page has one line per model: right and wrong of those that count, not readable, not answered, known mistakes.
- It runs as the Quick check does: on the phone or the NAS, now or 🌙 Tonight, each model alone on the Tiiny, no grader, no calculator. One run per model. With thinking models a question can take minutes.
- Its results have a table of their own in 📊 Quality statistics and stay out of everything the Quality levels drive (the hardest set, Gaps, the tests by themselves, "too easy", the Start tile, the writer and grader menus).
- Not in this build, on purpose: a part and a Start tile of its own, and the link into Recommended models. They follow once the pilot shows that the questions tell the models apart.

## What's new in 5.8.141 (NAS agent stays 2.9.53)

- Start: seven more tiles. The tests that had none (Memory test, Reuse check, Temperature test, Translate test) open their part of the Tests page; Create's three text tools (Classify text, Compare texts, Rank documents) open in Create. Sorted by type they stand with Test and with Create → Text; in an order of your own they come at the end, to be dragged where you want them.
- Recommended models, Scientific work: built-in picks. First InternScience/Sage-A1.5-Turbo, the one model in the Store made for science (its maker's FrontierScience-Research: 48.3, its base model 2.9; the maker's own figures, for the full model and partly with tools). On the Tiiny tested it was weak on long documents. Second Qwen/Qwen3.8-27B: GPQA Diamond 89.2 on its card, the best published of the Store's models, and Long document 10 in the tests. No test of this app ranks science yet, so these rest on public benchmarks.
- Recommended models, Video: MiniMax-H3-Turbo stays first; its reason is now its place on Artificial Analysis' open-weights video board (MiniMax H3: Elo 1159, first). New second pick: Pika-H3-Flex-Turbo (Pika H3 Flex: 1119).
- The built-in set is dated 28 Dec 2026. As with every new built-in set, it replaces a reviewed set once; picks your own tests put first stay first.

## What's new in 5.8.140 (NAS agent stays 2.9.53)

- VPN page, switching by itself: the two switches ("on automatically when I'm away", "off again at home") moved from WireGuard's part to the top of the page and apply to your primary VPN, whichever it is. They take effect at once, without Save. Your choices are kept. Until now only WireGuard was switched by itself.
- At home with "off again" on, the one of yours that is on goes off: WireGuard (known by its learnt address) or a Tailscale that is set up for the Tiiny here. A Tailscale app you use for other things only, and any other app's VPN, are left alone.
- Change to the secondary, with both set up: when the primary was switched on by itself or by Turn VPN on and the Tiiny still isn't reached 30 seconds after that began (WireGuard's own asking can take longer: then 6 seconds after it ended), the primary is switched off and the secondary on, with a line in Activity and a short notice. The primary is tried again only when your network changes. If the secondary doesn't reach the Tiiny either, nothing more is switched by itself until then.
- "WireGuard on" and "WireGuard off" in WireGuard's part, like Tailscale's two. A button by name switches just that VPN: no change to the secondary, and switching by itself pauses for 10 minutes as after any switch of your own.
- As before: switching by itself only while the app is on screen, at most once a minute (15 seconds after a change of network), and not during Find on my Wi-Fi.
- Not tried on a device yet: everything here was built from the code and the log of 28 December; the change-over in particular needs a real try away from home.

## What's new in 5.8.139 (NAS agent 2.9.53)

- The page "Test" is called "Tests", there being many of them: in the menu, the page's title and its ? guide, the Guide, the legend, every pointer of the kind "Tests → Decision test" in the app's texts and messages, the links in What's new, and this README. The chip of the tests' entries on the Activity page reads "Tests" as well, and so does a shared log; kept entries and your chosen filters are unchanged. A tile on Start is still a "Test", each being one test. The NAS agent's "Test" button in Connectors keeps its name: it is a button, not the page.
- NAS agent 2.9.53: its notices that point to the page say "Tests". Nothing else changed in it; update when convenient.
- Checked for this build: the Guide holds every change of 5.8.123 to 5.8.138 (each What's new item looked up in it). Changes older than that are checked in the coming full sweep.

## What's new in 5.8.138 (NAS agent stays 2.9.52)

- Live channels after a VPN change: the live NPU status and live models are tried again at once whenever the way to the Tiiny changes (a VPN comes or goes, home becomes away or the other way round), and a try that was under way during the change no longer switches the channel off for an hour. In the log of 28 Dec (15:12:52) both stood off after a switch from Tailscale to WireGuard (my fault: 5.8.137 covered only the change to or from the Tailscale address).
- The log no longer names an address in Tailscale's range: a failed request over Tailscale wrote the Tiiny's address there into the log (my fault).
- Seen at work with 5.8.137: over Tailscale both live channels connected a second after the route came on.

## What's new in 5.8.137 (NAS agent stays 2.9.52)

- The menu: Test and VPN moved below Settings, into the last part (Activity, Models, Settings, Test, VPN). The middle part is Automate, Chat, Code, Create, Gallery, Translate; an order of your own keeps its other places.
- Folders in the pickers (a fix): picking an image from the Gallery (the Gallery button where an image is the source, and in Chat) listed every image, whichever folder it was in. The picker now has the Gallery's folder chips (All folders, each folder with its count, No folder) and remembers the one chosen. The audio picker has them too.
- Web search in Code: a 🌐 Web search chip at the top, off until you switch it on, then remembered. On, the model has two more tools: web_search, and open_page for pages from its own search results only (no other address is read, since a file of a copied project could be written to send it somewhere). It is told to search with names and versions, never with the project's code. The searches go the way set in Settings → Web search, and what was searched and read stands under the answer.
- Tailscale: when the way to the Tiiny changes (over Tailscale now, or no longer), the live channels (NPU status, live models) are tried again at once. On 28 Dec both dropped on leaving home and stayed off: a channel that can't connect waits an hour otherwise.
- The log line "No longer reaching the Tiiny at its Tailscale address" is filed under VPN (it went under Unlock).
- Seen at work on 28 Dec with 5.8.136, away over Tailscale: a model loaded, a chat answer, and an answer read aloud over the live speech channel.

## What's new in 5.8.136 (NAS agent stays 2.9.52)

- A VPN page in the menu (after Translate): WireGuard moved there from Settings → WireGuard VPN, and Tailscale from Settings → Tiiny. Nothing in what they do changed.
- Primary and secondary: a switch on the VPN page says which VPN "Turn VPN on" switches. It is grey until both are set up (WireGuard: a tunnel name and the permission; Tailscale: its app on the phone and a Tiiny signed in with remote access on); with one set up, that one is used. "Turn VPN off" switches off whichever is on. The 🛡 in the status bar shows for either.
- The Tiiny over Tailscale: while the Tailscale app's VPN is on and the phone isn't at home, the app reaches the Tiiny at its Tailscale address. Your saved addresses are not changed, so "home" and what the NAS is told stay as they are. The NAS agent isn't in the Tailscale network: Automate, the tests on the NAS and its alerts need WireGuard or home. Unlocking after a restart isn't done over Tailscale either: the Tiiny's password goes only where it went before.
- Not in this build: switching by itself for the primary VPN and the change to the secondary after 30 seconds. By itself the app still switches WireGuard only, as before.
- A VPN with an address of Tailscale's own is no longer taken for WireGuard while WireGuard's address isn't learnt yet, nor noted as "another app's".
- The legend named Settings → Tiiny for 🔍 Look of the disk clean-up, which moved to the Models page in 5.8.134 (my miss).

## What's new in 5.8.135 (NAS agent stays 2.9.52)

- Tailscale, the second trial: "Phone: Tailscale on" and "Phone: Tailscale off" in the Tailscale card (Settings → Tiiny) ask the Tailscale app on this phone to switch its VPN. The app first sends it a message and waits 15 seconds; with no reaction it opens the Tailscale app's own switch page, which shows nothing, and waits 15 seconds more. The card and the log say which way worked and how fast. It is not tried while another VPN is on, WireGuard is left alone, and nothing switches by itself.
- TiinyOS update notice: the release notes are now also looked for where another project's code finds them (inside each version's "info" part). The notice of 5.8.131 would have come without notes. Still not seen at work: no update has been on offer.
- Proved with 5.8.134 on a Tiiny (service 0.1.64): the Tiiny answers the app at its Tailscale address with its usual API, and Sign out works.

## What's new in 5.8.134 (NAS agent stays 2.9.52)

- Disk clean-up moved to the Models page: a button beside "Free on the Tiiny" above the installed models opens it in a window. It is gone from Settings → Tiiny. The steps are unchanged (Look, tick, Clean up).
- Tailscale, a trial: "Try over Tailscale" in Settings → Tiiny, shown when the Tiiny is signed in, on and has a Tailscale address. With the Tailscale app on on the phone it asks the Tiiny once, read-only, at that address. It only goes out to an address in Tailscale's own range (100.64.0.0/10), since the request carries the API key. The card and the log say whether the Tiiny answered and which kinds of addresses it names for this; no address, account or key is logged. This is the first of three steps towards a VPN page with Tailscale beside WireGuard; the app still doesn't use the Tailscale address by itself.

## What's new in 5.8.133 (NAS agent stays 2.9.52)

- Tailscale on the Tiiny: while the Tiiny is still switching on or off, the card says so and its ✕ button reads "Cancel". It read "Cancel the sign-in" for any change under way (my fault, found in the log of 28 Dec). Sign in, Switch on and Switch off were tried on a Tiiny that day and worked.

## What's new in 5.8.132 (NAS agent stays 2.9.52)

- Tailscale on the Tiiny (Settings → Tiiny): the card shows whether the Tiiny is signed in to a Tailscale network and whether remote access is on, and has Sign in, Switch on, Switch off and Sign out. Sign in asks the Tiiny for a link and opens it only if it leads to login.tailscale.com; you sign in on Tailscale's own page, and the app never sees that login. Switch off and Sign out are tapped twice. Nothing changes by itself.
- What this first build does not do: it doesn't use the Tiiny's Tailscale address by itself (you still reach the Tiiny at its usual addresses), and the NAS agent isn't reached over it. Tiiny doesn't document these requests; before this build only the status request had been seen answering on a Tiiny (service 0.1.64). The log names each answer's HTTP code and field names, never the account, an address or a key.

## What's new in 5.8.131 (NAS agent stays 2.9.52)

- A notice for a newer TiinyOS: the app asks the Tiiny once a day, and when Settings → Tiiny or About opens, whether a newer TiinyOS is offered. A new version is told once: a notice on the phone, a line in the log, and a line in Settings → Tiiny, with Tiiny's release notes when its version list gives a text for it. Nothing is downloaded or installed; that stays with the TiinyOS app on your PC. No update has been on offer while this was built, so the first real one will show whether the notes are read rightly; the log then names the fields of that version's entry (names only).

## What's new in 5.8.130 (NAS agent 2.9.52)

- NAS agent 2.9.52, the Tiiny's daily summary: a test pauses only when the Tiiny says a summary run has started and its deadline is still ahead. Until now a model the Tiiny listed as running counted too; on 28 Dec that was the test's own model, and a Reference test paused for a summary nobody wrote. Update the agent to 2.9.52.

- TiinyOS update check, at home: it now takes both of the Tiiny's addresses to tell whether the phone is at home, as the rest of the app does. With a Tiiny on Wi-Fi and cable the check held "not at home" on the home Wi-Fi and was never asked (my fault, seen in the log of 28 Dec).

## What's new in 5.8.129 (NAS agent stays 2.9.51)

- Quality test, the translation task: with Writer on Automatic, who writes it anew, who checks the new task and who grades it now follow the Translate test, not the task's own marks. On 26 Dec a faulty translation task gave its own marks and by them chose its next writer. With no Translate mark that counts, the task's own marks are used as before. A writer you choose by hand still writes the whole set.

## What's new in 5.8.128 (NAS agent stays 2.9.51)

- Quality test, Writer: every chat model on your Tiiny can be chosen to write the next Quality set. The menu is the one of the grader menus: by result, best first, each with its grade and its Translate mark, then the models not tested yet. Until now it offered only 1st and 2nd place of the newest set (3rd when close), so one faulty task could keep a good writer out: on 27 Dec DaisyRose and Arete couldn't be chosen. Automatic (task by task) is unchanged.
- Quality statistics, Clear this table: under each table, it deletes that set's kept results and its unfinished tests (tap twice). Clear history still takes all tables.

## What's new in 5.8.127 (with NAS agent 2.9.51)

- Quality sets, the Translation task: the set of 26 Dec asked for Zurich dialect, and its grading rule took single spellings for the only right ones and contradicted the task (it failed "ss" in loanwords, which the task asks for). DaisyRose, strong in the Translate test, got 2 of 10; that one mark moved "Chat, careful" from DaisyRose to Ornith (averages 9.28 and 9.78 with it, 9.71 and 9.82 without). The cause: writers are told to add a demand only the best meet, and went from "German as written in Switzerland" to dialect. Now the writer is told: a standard written language, never a dialect; the rule names meaning, tone and idioms, no single spelling or wording. The checker turns down a task that breaks this. To use it: ✦ New Quality set with only Translation chosen; its marks are asked again.
- Quality statistics, why a mark is what it is: the grader's short reason is kept with every mark (up to 200 characters). Tap a mark to read it. Tests from before 5.8.127 have none.
- Recommended models, the 🏆: only a pick the tests changed carried it. A pick your tests measured and left first stood under "your tests agree, or haven't measured it", with the built-in set's older figures. Now it carries the 🏆 and today's figures under "By your tests", and the second chapter is "From the set: not measured by your tests yet". For Translate the reason names the Translate test (it named the Quality set).
- Read aloud: 🗣 on another answer while one is read stops that reading and starts the new one. It was turned away with "Wait a moment". An answer being read as it is written gives way too.
- The review by the Tiiny's AI: functions it asked about and no reviewer answered for are looked at again next time, and the log names them. Their Store models counted as seen, so they were skipped until the Store changed.
- TiinyOS update check at home: when the question can't be put, the log says why: once per start when the request on port 5555 failed or got no answer, once per TiinyOS version when the app doesn't take the network for home. On 27 Dec it said nothing.
- NAS agent 2.9.51: in the Decision test's project-search and web-and-files sets, the first question without an answer is logged with its reason; the retry line for a cut-off answer has its full stop.

## What's new in 5.8.126 (with NAS agent 2.9.50)

- Scientific work, a new function in 👍 Recommended models: for research-level questions in the natural and life sciences and in medicine, where being right comes before speed. The built-in set names no model for it, so its row says "No pick yet". ✦ Update with the Tiiny's AI looks for one among the Store's chat models, by the benchmarks that measure science (GPQA Diamond, Humanity's Last Exam, SciCode, ScienceAgentBench, LAB-Bench, ChemBench); as with every change, two reviewers must agree and name a figure, and you accept it or not. No test of this app ranks it yet.
- Every Store model is a candidate in the review: models with "abliterated", "heretic" or "uncensored" in the name were left out of the review's list, thrown away when a reviewer picked one, and told to the reviewers as "never picked". All three are gone, as decided on 26 Dec (5.8.114 had done it only for the ranking by your own tests). The built-in set still names none of them.
- The next review looks at every function again, not only at what is new in the Store: its question has changed. A review queued before this update keeps the old question and doesn't count as the new one.
- NAS agent 2.9.50: the benchmark lookup before a review's question covers those models too.

## What's new in 5.8.125 (NAS agent stays 2.9.49)

- Live speech stays on after one error: on 27 Dec MOSS-TTS-Nano's live channel sent an error of the Tiiny's ("internal_error") after 13 seconds of sound, and the app then took MOSS the usual way until it was started again. Now only that text is finished the usual way, and the next one is tried live again. A model that sends no sound at all within the wait still goes the usual way for the session.
- Video, extending the first frame: it goes on when you leave the Video page. Back there, the line says it is still at work, and the result becomes the first frame by itself. It used to be lost for the page, and the image had to be picked by hand.
- Recommended models, ✦ Update with the Tiiny's AI: the line after queueing now always says that the reviewers' changes are put to you when all are done. With the night shift already on, that sentence was dropped.
- Gallery, ▶ Preview on a Code project: closing the preview goes back to the Gallery, on the 💻 Code chip. It used to leave you in Code. What you send from the preview to the box still stays in Code.
- Video, first frame of another shape: the line no longer names the image's size in pixels. For an image above 1,536 a side it named the size of the preview, not of the image. The shape check itself was right.
- Gallery, under the 💻 Code chip: Remove folder, Rename folder and 📥 Import are no longer shown there (folders and Import are for images and the like, not for projects). By day, By month, By year and No groups are hidden there too (projects are one list), and the search box says what it searches there: project names. The folder you were in is kept for when you go back.

## What's new in 5.8.124 (NAS agent stays 2.9.49)

- Answers read aloud as they are written: Chat options → 🗣 Read answers aloud, one switch for all chats, off to start with. With it on, a new answer is spoken while it is written: whole sentences are taken as they are complete, short ones joined, and said one after another by the Read aloud model chosen in Create, in the voice the chat's speak tool uses. The whole answer is read. Code and tables are named, not read; addresses are left out; the thinking is never read.
- Two stops: ■ Stop reading under the answer ends the reading, and the answer goes on being written. The chat's own ■ Stop ends both. When the writing is over and the voice still speaks, the answer's 🗣 button is its ■ Stop.
- The voice model: switching it on loads the Read aloud model beside your models if there is room (nothing is unloaded for it). Where it isn't loaded, where your saved voice is a recording (those can't be spoken live), or where the model's live channel gives nothing (MOSS-TTS-Nano), the answer is read once it is finished, as 🗣 Read aloud does, and a line under it says why.
- Measured, not promised: the Tiiny speaks one text at a time, so each piece needs its own request, and nobody has measured yet how long the pause between two is, or how much slower a model writes while the Tiiny speaks. Each answer read this way writes one line to the log: the delay from the first written word to the first sound, the longest pause between two pieces, and the characters a second written while the Tiiny spoke and while it didn't.
- Limits: one answer is read at a time (an answer of a second chat meanwhile isn't). The last sentence can wait a few seconds while the helper writes the follow-up ideas.

## What's new in 5.8.123 (with NAS agent 2.9.49)

- Video, a first frame of another shape than the clip: the app sends your image as it is, beside the clip's size, and never fitted it. Now a line under the image says when its shape differs, and Extend to … paints it out to the clip's shape with the model that extends images (your image in the middle, nothing stretched or cut) and takes the result as the first frame. It is kept in the Gallery too. A clip larger than 1,024 a side gets the largest size of exactly its shape (1344 × 768 → 1008 × 576).
- Extend the image, sizes you keep: ★ Keep this size keeps the typed width and height as a chip (up to eight, the last one first); a tap fills the fields, Forget this size takes it off. The two sizes of a 480p video's first frame (480 × 832, 832 × 480) are offered beside your own.
- A stop is a stop: while an answer or a translation is spoken, the ■ Stop in the status line ended the speech but the job was logged as "failed: Stopped" and the word "Stopped" shown as an error. It is logged as stopped now, whichever stop was used.
- NAS agent 2.9.49: an answer the Tiiny ends before its end with an error of its own ("Upstream chat stream failed", "… timed out waiting for data") is asked once more after 10 seconds. On 26 Dec two tasks of a Quality test stayed without an answer for it.
- Looked into, nothing to mend: the Tiiny's measured NPU memory can be far below what the loaded models register. Qwen-Image-2.1 registers 63% of the NPU, but its memory shows in the measure only after it has worked; the log's line says what the Tiiny reports.

## What's new in 5.8.122 (NAS agent stays 2.9.48)

- Folders in the Gallery: groups of your own, like folders on a computer. 📁 New folder makes one; mark items (long-press), then Move to folder puts them in, takes them out ("No folder") or makes a new folder for them. An item is in one folder or in none. The folders stand as chips under the kinds ("All folders", each folder with its count, "No folder"); the kinds, the search and the headings by day work inside a folder, and a card says which folder it is in. Rename folder and Remove folder show for the folder you are in; removing a folder never deletes anything, its items are in no folder afterwards. The files stay where they are, and the folders go into the backup with the Gallery. They are called folders because "No groups" is already the Gallery's word for a list without date headings.
- Code projects in the Gallery: the 💻 Code chip after the kinds lists your projects, the one changed last first, each with its number of files, size and date. Delete (asks first: there is no Undo for a project), Edit (opens the project in Code) and, for a project with a web page, Preview (opens it in Code with the page shown). The search finds a project by its name.
- Recommended models in three chapters: "By your tests", "From the set: your tests agree, or haven't measured it" and "From the set: no test ranks these". Since 5.8.113 that stood after every function's title and made each title two or three lines long. Within a chapter the functions keep their order.
- Translate's Translating model menu is ordered by your Translate test, best first, where it was A to Z: by the mark for the direction chosen (English → Czech, say) where a model was tested in it, else by its mark over all directions (said so); the untested follow A to Z, and Automatic stays on top. In 5.8.116 only the two grader menus were ordered this way.
- The Temperature test takes any number of models. The limit of 12 had no reason but the time (about ten minutes a model), which the page says; Quality keeps its 12, because its grader's room grows with the models.
- Speech: a voice model whose live channel gave no audio is asked for the whole file at once from then on, until the app is started anew. MOSS-TTS-Nano sent one progress message and nothing more (27 Dec), so each reading began with 20 seconds of waiting.

## What's new in 5.8.121 (NAS agent stays 2.9.48)

- 📥 Import in the Gallery: images from the phone become Gallery entries (up to ten at once), read as the edit tools read them (upright, at most 1,536 pixels on the long side). A reference, such as a character you want in several scenes, is then at hand for every edit. Nothing is sent anywhere.
- Extend the image to an exact size: besides All around, Taller, Wider and the shares, a width and a height in pixels. Up to 1,024 a side and in steps of 16 (what the edit model is sent); a typed value is taken up to the next step, and the window says the size it will be made at. Your image stands in the middle, made smaller only if it doesn't fit, and the rest is painted. If the image already fills the size, the window says there is nothing to paint.
- Speech heard as it is spoken, three mends after the log of 26 Dec (MOSS-TTS-Nano: first audio 35 seconds after asking):
  - A voice model that first reports progress is waited for (up to 90 seconds; 20 when nothing at all comes), and the line under the answer says "The Tiiny is preparing the speech". In 5.8.120 the app gave up at 20 seconds and asked anew, which the Tiiny refused.
  - When the app does ask for the whole file after a live reading, it waits for the Tiiny to finish the one before (it answered "concurrency limit" and the reading failed): asked again every 3 seconds for up to a minute.
  - ■ Stop and the waits act at once. The reading used to sit inside the connection, answering the Tiiny's pings, for up to 30 seconds; a watcher now closes the connection. A stopped reading is logged as stopped, not as failed.
- The log says how many characters a live reading was asked for and the Tiiny's stage and part numbers as they change.

## What's new in 5.8.120 (NAS agent stays 2.9.48)

- Speech heard as it is spoken (🗣 Read aloud in Chat, Translate's Say aloud, Create → Voice): on 26 Dec a reading stayed silent for over a minute and gave a blip when it was stopped. Android starts a streamed sound only once enough of it has been written; a short first piece waited in the phone's buffer unheard. The sound now starts with the first tenth of a second.
- If no piece of audio comes within 20 seconds of asking, the app stops waiting and fetches the whole file the usual way. Before, every progress message from the Tiiny set that wait back to its start, so it never ended.
- The log says how each live reading went, a stopped one too: how many pieces came, how many seconds of audio, in how long; and the kinds of message the Tiiny's speech channel sends (their fields' names only, up to four).

## What's new in 5.8.119 (NAS agent stays 2.9.48)

- 🗣 Read aloud under a finished answer in Chat (between Copy and Share), the first stage of reading answers aloud. It says the answer with the Read aloud model chosen in Create, as the chat's own "speak" tool does: in the voice chosen in Create → Voice, your saved recording where the model takes one, else the model's own voice (said under the answer then). Where the Tiiny's live speech channel works you hear it as it is spoken; otherwise it plays when it is done. ■ Stop ends it, on the Tiiny too.
- What is read: code blocks and whole tables are left out and named in one word ("code", "table"); web addresses are left out and a link's words are read; the thinking is never read. As in Translate, up to 3,000 characters are spoken: of a longer answer the start, to the end of a sentence, and a line under the answer says so.
- If the voice model isn't loaded, it is loaded for the reading and your models are put back; the chat's model stays loaded when "Keep the chat model loaded" is on.
- "Web and files only when a message needs them": the wording trial of 5.8.118 found the one d3-lite understands (the three answers described by the message alone): all 12 needed searches kept, none of 16 needless ones made. That wording is now the real one, and the app no longer tells the model that a message stands in a project's chat, which had no effect.
- Its set in the Decision test grew from 18 to 30 messages (ten each for the web, the files and neither). The twelve new ones were written before any model saw them, so a pass isn't just the wording fitted to its own set. The pass mark keeps its proportion: 27 right and at most one needed search left out. A result of the 18 messages of before doesn't count: the switch says the set has changed, and one more run of the Decision test decides.
- The trial itself is out of the app again (64 requests fewer in a Decision test). Reading aloud while the answer is written (the second stage) needs a measurement on the Tiiny first; that is not in this build.

## What's new in 5.8.118 (with NAS agent 2.9.48)

- A trial, to find the wording a decision model understands. On 26 Dec d3-lite got every web message and every "neither" message of the web-and-files set right and missed all six files messages: it judges a message by itself, so "When does the contract end?" in a project's chat looked like general knowledge to it. The Decision test now also asks the set in three wordings in the same run (as today; the answers described by the message alone; two yes-or-no questions) and says for each how many of the 12 needed searches the app would keep and how many of the 16 possible needless ones it would make, with each message it gets wrong. It stands under "Missed questions" in Statistics. About 64 short requests more for a classification model; nothing changes in your chats, and the switch goes by the set as before.
- NAS agent 2.9.48: the Decision test there asks the trial's requests as the app sends them and hands the raw answers back; the app judges them.

## What's new in 5.8.117 (with NAS agent 2.9.47)

- The Decision test keeps which pairs and messages of its two new sets a decision model missed, each with the likelihoods it gave and, for a message, whether the app would have left the needed search out. They stand under "Missed questions" in Statistics and in the text you copy or send. Before, only the counts were kept, so a set that wasn't passed didn't say where.
- NAS agent 2.9.47: the Decision test there notes the same, and the app asks for this agent for it.

## What's new in 5.8.116 (with NAS agent 2.9.46)

- Project search, the decision model's first further use (Test → Decision test, a switch, off to start with): in a project's chat the decision model reads each passage found for your question and says whether it helps answer it. A passage with a clear no (75% sure) is left out; the order of the others stays and two always stay. If the decision model isn't loaded, fails or is slow (10 seconds for the whole check), the passages go as found. The log says how many were left out.
- The Decision test asks a classification model a second, fixed set: 16 pairs of a question and a passage, eight that help and eight that don't (five of them near misses). The switch can only be turned on when the model's newest result has 14 right and at most one helpful passage called no; until then it is greyed out and says why. The statistics line of a model shows its result.
- Web and files only when a message needs them, the decision model's second further use (a second switch there, off to start with): before an answer the decision model says what your message needs: the web, the project's files, or neither. In a project's chat the files aren't searched for a message like "Shorter please". With the chat's Web search on, a chat starts without it; the first message that needs the web turns it on, and it stays on for the rest of that chat (until the app is closed). Changing it from message to message would make the Tiiny read the whole chat again each time. With Web search off the web is never used, as before. A search is left out only when the model gives it 25% or less; if the model fails or takes over 5 seconds, all is as without the switch. The log says what it answered and what was left out.
- The Decision test asks a third, fixed set for it: 18 messages, six that need the web, six the files, six neither. The switch can be turned on when 16 first choices are right and at most one needed search would have been left out. Statistics has a column for each new set.
- "Graded by" (Translate test) and "Reference graded by" (Quality test) list the graders by result instead of in the Tiiny's own order: the models graded in the hardest Quality set with results, best first, each with its grade and, where it has one, its Translate mark; then the untested, A to Z. ☑ marks the chosen one, ● a loaded one.
- The Recommended models window and the window behind a 👍 use the broad form of the statistics windows (96% of the screen, at most 720 dp): the reasons had grown and wrapped into many short lines.
- NAS agent 2.9.46: the Decision test there asks both new sets, and the app asks for this agent for it.
- The Guide checked against the code, step by step (171 steps): about 95 statements with a number, a name, a place, an order or a limit were looked up where the app does them. Eleven sentences had been found wrong or out of date in the passes before and went right in 5.8.114 and 5.8.115; this round found no further one. What only a run on a Tiiny can show (a model's own frame counts, GitHub's answers, a page's prompts) is not proven by this.
- Translate test: the Russian prose passage (Nikolai Leskov, Soboryane, 1872) names the edition it was compared with. Its text is unchanged, so earlier marks still compare.

## What's new in 5.8.115 (NAS agent stays 2.9.45)

- No more "The Tiiny stopped loading … without giving a reason" right after a NAS job was stopped or taken out of the queue: the job's own load ending is not a drop (26 Dec 2026, 06:30).
- 3D: when the phone runs out of memory on a 3D result, the message says so and what helps, instead of "Try a smaller file or size".
- "The hardest test with results" now really falls back to the Quality set before the newest one, as the Guide said. Until now a new set that no model had run yet sent everything straight to the Reference: the recommendations by your tests, and who writes, checks and grades (26 Dec 2026: Chat, fast changed its pick the moment a new set arrived).
- Recommended models, the review by the Tiiny's AI (the last part of the rework): it proposes changes instead of writing a new set. Up to three chat models on the Tiiny review in turn (the recommended ones first, then the largest that think). A change is proposed when two reviewers agree on it and its reason names its evidence (a figure, or what was measured on this Tiiny); with one reviewer it is proposed and marked so. The proposals stand at the top of 👍 Recommended models with the pick now, the one proposed, its reason and who agreed: Accept, or Keep as it is. What was not proposed, and why, is in the log.
- The review looks only at functions where something is new since the last one: a Store model not seen before, a newer test result, a new mark of yours. The first review looks at all. Your own 👍/👎 marks per model go to the reviewers with your test results.
- A review with three reviewers takes about three times as long. At night on the NAS each reviewer is a job of its own; the changes are put to you when all are back (or after 36 hours with those that answered).
- Temperature test: "didn't think" settles a model only after three runs in which it didn't think (5.8.114 settled it after one; gemma-4-26B-A4B-it thought in its second run and not in its first). Until then the model stays open and the automatic tests ask it again, once per run still owed.
- 3D: the last step's result is written straight into a file instead of being held in the phone's memory. A shape made without Simplify failed with "Not enough memory on the phone" (26 Dec 2026, TRELLIS.2-4B, twice). The log names the result's size.

## What's new in 5.8.114 (with NAS agent 2.9.45)

- Buttons side by side: in Recommended models (Built-in set, Download missing, Tonight, Update with the Tiiny's AI) and in the tests (Statistics and Tonight beside the start button, the ⓘ last). A row that wraps: when they don't fit beside each other they go below each other.
- New Quality set and its Tonight are greyed out while no model has run the newest Quality set. A tap wrote another whole set and dropped the unrun one; the monthly renewal waits too. A Writer with Whole set still writes one on purpose.
- Recommendations by your tests count every tested model, also those with abliterated, heretic or uncensored in the name. The built-in set and the review leave them out as before.
- One way of writing a day with a time, a number with one decimal and a duration ("1 min 30 s", "24 s" instead of "0 min 24 s").
- NAS agent 2.9.45: the log line on the Tiiny's daily summary comes only when something but its attempt times changed.
- Temperature test: a model that doesn't think in any of the test's tasks now has the result "didn't think" and is settled for this TiinyOS. Before, it was left open as "didn't get far enough" and showed as open on the Test page. Earlier such results are read the new way.
- A safeguard: an encrypted chat stays closed where the unlock can't be asked (no case is known where it could open without it).
- Gaps: a Reference grader gap can no longer be marked as tried by another grader's name.
- Quality test: the line under the choices says that each task's writer grades its answers, where that is so.
- Models: the Types menu is A to Z by the words shown.
- Statistics: a sentence about Qwen models and 4,000 tokens had no source and is gone; the Reuse check measures this per model.

## What's new in 5.8.113 (NAS agent stays 2.9.44)

- **Recommendations follow your tests.** For the functions this Tiiny's own tests can rank (chat careful and fast,
  code, translate, describe an image, uses tools, long documents, the helper, the decision model), a tested model
  stands first when it clearly beats the set's pick: by more than 0.3 marks, or, for the fast functions, more than a
  tenth faster while within half a mark of the best. The rules of 23 Dec: a pick that wasn't tested stays; within the
  band it stays; the careful chat pick also serves a neighbouring function where it is as good; results from an older
  version of a model don't count; the decision model and the helper must pass a floor and fit beside a chat model;
  models made to drop their safety training are no picks (choose them by hand as before). Models → 👍 marks such a
  pick 🏆 with its figures and says for every function whether its pick is by your tests or from the set, and which
  functions no test ranks. The log says when a pick changes.
- **32 functions (22 before), a built-in set of 25 Dec.** New: Code, Translate, Describe an image, Uses tools
  (Automate), Long documents, Decide how to think, Voice cloning, Dialogue with several voices, Voice change,
  Vectorise. The chat picks name what this Tiiny measured on 25 Dec: DaisyRose and Arete for careful chat,
  Qwen4-35B-A3B and Ornith for fast chat and code, Arete and Ornith for translating, Qwen3.5-9B-Turbo as helper,
  d3-lite to decide. GLM-OCR is no pick any more. Code's, Translate's and Describe's model menus show their own picks,
  and Automate's the picks for using tools.
- **Your own mark on what was made.** 👍 Good and 👎 Not good under a result; tap again to take it back. Counted per
  model and shown in the model's 📊: the figure for what no test ranks (images, speech, music, video, 3D). Kept on the
  phone and in the backup.
- **Harder checked tasks in the next Quality set.** Five kinds gave all 14 models 10.0 on 25 Dec, so they told
  nothing apart. Arithmetic: two train rides told by the clock, each with its stops, a wait between them and a delay
  inside the second. Arithmetic with times: a third phase with a leak. Long text: a second correction takes the first
  back for one gate, so the newest number is the wrong one. No tool fits: near misses that sound like a tool's subject.
  Not in the text: three tempting years instead of one. The app still checks each by itself. The Reference set is
  unchanged.
- **Models:** a model you unload shows as unloaded at once. On a bad connection the list read after the unload
  could time out; the model then went on showing "Loaded" and was unloaded a second time (25 Dec, away on a slow
  line).

## What's new in 5.8.112 (with NAS agent 2.9.44)

- **NAS agent 2.9.44: small faults found by reading the whole agent line by line.** The email tool takes "24h" or
  "the last 48 hours" for its hours (it answered with an error for anything but a bare number). One of several images
  that fails after others were made is named in the log. A web page with an unknown charset is read as UTF-8 instead
  of failing. The kept loading times and memory figures can no longer lose a change when two parts of the agent write
  at once. A Qwen grader asked again without thinking gets Qwen's own values for that. The encryption report no longer fails
  on a setup without its Tiiny part.
- **Found by reading the app line by line.** The language menus of Voice, Transcribe and Song are A to Z after
  "Auto", as every menu. An automation's window shows Delete, then Save (A to Z; Save stood first, and the check
  of dialog buttons could not see it: it can now).
  A backup file cut short says "This backup is incomplete." (it showed "EOFException"). Of several photos
  attached at once, one that can't be read no longer stops the others. The thinking line counts under 1,000
  characters as they are (it said "0k"). An agent's email tool on the phone takes "24h" too, as on the NAS.
  "Send now" on the waiting line no longer sends what Send itself would refuse (an image to a model that can't
  see it). In Code's file window Copy has its word, and "Keep editing" carries ✕ as everywhere.
  Connectors: the NAS agent's buttons (Save, Test, New key, Forget certificate) wrap onto a second line instead of
  being squeezed.
  ■ Stop while a chat or Code request waits for a busy Tiiny is heard at once (the question was sent once more after
  up to 20 seconds).
  Disk clean-up: one missed answer while the Tiiny looks or cleans no longer leaves the card at "Looking…" with
  both buttons greyed; it asks again.
- **Update check: no false "is the newest".** When GitHub limits its normal answer, the app reads GitHub's list of the
  newest ten releases instead. With ten betas in it and Beta switched off, the app found no release for everyone and
  said its own version was the newest. It now says that it couldn't check, and the daily check tries again.
- **Test page: the Reference switch names its 18 tasks** (it still said 13).
- **Models: Types lists the Store's kinds too**, not only the kinds of your installed models.
- **Loading a model: an unusual error on the way is said**, where it could close the app.
- **Store: Sort is A to Z** (Name, Newest, NPU load; it began with NPU load). **Always ready:** Read aloud stands
  before Read text.
- **Restart the Tiiny:** the question says who unlocks it afterwards by what is set up; it promised the app would,
  also with automatic unlocking off.
- **About → Built with** names four parts it had left out: Media3 (videos), AndroidSVG (vectorised images),
  Google's model-viewer (3D) and the six typefaces.
- **Speed statistics:** the sort chips are A to Z (Fastest at code before Fastest main); Share also gives Helper ×2
  and the waits by chat length, which the tables showed and the text left out; the note under Your chats says the
  waits come from every answer, the speeds from answers of 50 tokens or more.
- **Start settings** (⚙ on Start) has a ✕ in its title: it was the one window that closed only by a tap beside it.
- **Settings read after a hiccup of the phone's key store:** a read in which the API key or a password couldn't be
  opened is no longer kept in memory; it had stood for "not set up" until a setting changed or the app started again.
- **System test → App updates:** when GitHub limits requests and its short list holds nothing for your channel, the
  line is — (not checked), not ✗. **Temperature statistics:** the note under the table now explains Longer task,
  Split, task, Right and Took as well.
- **NAS agent 2.9.44, images:** when the connection breaks off while the agent asks the Tiiny for an image by the
  streamed route, the plain route is asked once before the job fails (it ended the job at once). A second image
  may be made on the Tiiny in that case.
- **A model update the Tiiny doesn't start:** the message gave "it says the model is already downloaded" as the
  reason whatever the Tiiny had answered; it now gives the Tiiny's own answer. **"Not enough NPU room":** the note on
  why a model counts for more than it registers also names the Memory test, the third source of such figures.
- **Test → Timings:** a reading model the Tiiny answers through its chat route (GLM-OCR) now gets its Reading
  figures too; its reads were never noted.
- **Create → 3D:** a result is named by what was made. Where the 3D model offers no texture or no simplify step,
  the step was left out but the result still read "Textured 3D model · PBR texture" or gave the polygon budget.
- **One order for every row of buttons (your decision of 25 Dec).** A to Z with the button that leaves things as they
  are (✕) last, now also on pages and cards: Activity's chosen entries, the Gallery's and Results' marked rows,
  Connectors (email, NAS agent, the guides), the chat's "Make more with it?" and stopped-answer cards, an automation's
  Edit and Run now, the Quality gaps row, Quick edits' painting row, a 3D result's two buttons, the statistics' foot,
  NPU faults, a guide's Copy and Share. In every Stop question "Keep going" stands last. A check keeps new rows in order.
- **Automate:** the same automation is no longer started twice at once on the phone. Run now says "running already"
  when its schedule has just started it; a scheduled start that falls into a Run now is skipped, and the log says so.
  Before, the run that ended first loaded your models back under the other and took its Stop away.
- **Chat, several files attached together:** they share the 60,000 characters, so the start of each goes along (two long
  files: half each; a short one whole, its unused share to the others). A file that is cut says so. Before, the first
  file could fill the room alone and nothing of the second went along. The model is told that it holds the start of
  each and reads what is cut from the first part on.
- **Small faults.** Deleting results twice within the Undo time no longer lets the first lot show again for a moment,
  and a delete is carried out when the page is closed for good meanwhile. A restore whose data has to be copied into
  place is copied beside it first and moved in whole. Dictation started from a tile or widget waits like the button
  while the helper works. "What do you have?" opened from Settings can be left with ✕. A backup's log line about
  sealed files over 64 MB is said only for sealed ones.
- **Harmonised.** Plurals come from one place (41 texts). Start settings' order choices, Settings → Web search →
  "Search with" and the sort chips of the Quality and Translate statistics stand A to Z (each table opens sorted as
  before). The status panel writes the NPU memory as the status bar does (one decimal under 10 GB) and marks free
  storage red under 20 GB, as Models and the Store do (10 before). The Unlock section's Save shows after a change, as
  in the other sections. Always ready's model menu keeps each name on one line. The quiet status bar's signs have a
  long-press note. A model's Load note gives its own loading time where known. The legend's ↓ names sort direction.
- **Verified and mended.** Telemetry → Share summary lists the phone's own NPU faults too, as the graph does. Always
  ready no longer counts a load as "dropped by the Tiiny" when the Tiiny wasn't reached or was locked. The Memory
  test's note tells a refused second request from a refused first.

## What's new in 5.8.111 (NAS agent stays 2.9.43)

- **Dialogs fit the screen.** On a square screen "Shut down Tiiny Remote?" lost its Cancel below the edge when many
  models were loaded. Every dialog is now held to 85% of the screen's height, its text scrolls when it is too long,
  and the buttons stay on it. The image picker of a message and the tour's card give way the same way.
- **Dialog buttons in one order.** All buttons of a dialog stand in one row, A to Z by their word, with the button
  that leaves everything as it is (✕: Cancel, Not now, No, Keep it on…) always last. They go below each other only
  when they don't fit side by side, whatever Settings → Labels shows. Two automatic checks keep both rules.
- **New models: a seventh switch** in Test → Test automations. A model without a result gets the Memory test, the
  Reuse check, the Translate test (the Test page's languages, its grader) and the Speed test (paired with your
  helper, where the two fit on the NPU together). All open jobs go into tonight's queue at once; each model is tried
  once per version, and ✕ in the queue gives it back. Decision, Quality, Quick check, Reference and Temperature keep
  their own switches.
- **Gaps counts missing prose marks.** A Translate result from a language that got its prose passage in 5.8.110 is
  run again once, so the prose column fills.
- Tidied: the statistics windows' row of buttons no longer takes a "close" it never used.

## What's new in 5.8.110 (with NAS agent 2.9.43)

- **Translate test: literary prose in all 19 languages.** Eight more passages: Arabic (al-Manfaluti), Czech (Čapek),
  Hindi (Premchand), Korean (Kim Yu-jeong), Polish (Orzeszkowa), Russian (Leskov), Turkish (Ömer Seyfettin) and
  Ukrainian (Nechuy-Levytsky). Each is a few sentences from the middle of a work long out of copyright, with its
  edition named under ⓘ. Arabic, Hindi and Turkish are marked unreviewed: typed from a page, or no edition named.
  Kept results from these languages show no prose mark until the test is run again; Gaps doesn't count that.
- **A night test waits for the Tiiny's own daily summary** (NAS agent 2.9.43). While the Tiiny reports that its
  summary runs, a test pauses before its next question, model or grade, and goes on 5 minutes after. One pause lasts
  an hour at most. What "runs" looks like is read from the names of the Tiiny's fields; no run has been seen yet, so
  the agent logs those fields whenever they change (names, times and state words only).
- **The NPU's state in words.** While the NPU isn't ready, the status panel and the log say so: restarting
  ("resetting") or being checked ("verifying"); any other state as the Tiiny says it.
- **A project file of the same name asks first.** Adding a file whose name the project already has asked nothing and
  replaced the old copy. Now: Replace, or Keep the old.
- **About** says "TiinyOS service" for the version the Tiiny reports, as the rest of the app does.
- **Fixed: the upload trial ran beside a NAS test.** Right after an app start the app didn't know the NAS's queue yet
  and took that for an empty one. The trial now asks the NAS itself, runs only when it runs nothing, and is tried once
  more. A cut-off answer is logged as saying nothing either way.

## What's new in 5.8.109 (NAS agent stays 2.9.42)

- **Disk clean-up** (Settings → Tiiny; needs TiinyOS service 0.1.64 or later). 🔍 Look asks the Tiiny what is left
  over on its disk, by kind: broken downloads, files from installing models, unused agent files, unused update files.
  Nothing is removed by looking. Tick the kinds, then 🧹 Clean up removes them after asking, and says what was freed.
  What counts as left over is the Tiiny's decision. Not offered while a download, the app's own work or a job on the
  NAS is running. The requests aren't in Tiiny's developer pages; they were learnt from the MIT-licensed
  tiiny-control-panel by 0xStian.

## What's new in 5.8.108 (NAS agent stays 2.9.42)

Three faults seen in the first log of 5.8.107.

- **All gaps: the sending no longer stops when you leave the page.** After six blocks the log said "couldn't send them
  all"; the rest was never sent.
- **The TiinyOS update check is asked at home only, and asked again there.** From away it got no connection on the
  port Tiiny's pages name, which says nothing about the Tiiny itself.
- **The daily summary's last outcome and its times are shown** (state words and times only), asked once more: the hours
  alone don't say whether it ever ran.
- A test taken out of the NAS's queue is named once in its log line, not twice.

## What's new in 5.8.107 (NAS agent stays 2.9.42)

Groundwork for the planned parts (disk clean-up, the TiinyOS update notice, Tailscale, upload once), and small fixes
from a re-reading of the app.

- **Five more questions to the Tiiny, each asked once per TiinyOS version.** As in 5.8.105, only the form of each
  answer goes into the log (field names, yes/no, numbers, a state or version word), never names, addresses or keys:
  - disk clean-up again, this time with the Tiiny's own serial number sent along (without it the Tiiny refused: "invalid
    device target"); the number goes only back to the Tiiny and not into the log;
  - the update check as Tiiny's developer pages describe it (it looks for a newer TiinyOS; nothing is downloaded or
    installed);
  - the hours and the model of the Tiiny's own daily summary (two plain reads);
  - an upload: a tiny image the app draws is uploaded, shown to a seeing chat model that is loaded already, and
    deleted again. It is not tried while the app is at work, a model loads, or the NAS runs a job.
- **Gaps: no count without a job.** Translate gaps showed as open when no grader for Translate was known, though
  nothing could be sent for them.
- **Memory test: the model menu's rows are A to Z** ("All but video, 3D and music" before "Clear the list"), as in the
  other tests.
- **Six explanations in shorter sentences** (Quality "three levels", the legend's ↻ row, "really about …" under a
  model's NPU share, Apply temperature settings, what the speed test measures).

## What's new in 5.8.106 (NAS agent stays 2.9.42)

- **A new Quality set is checked, or it isn't kept.** On 24 December the check of a new set failed twice: between the
  writer and the checker, the helper model loaded itself, and the checker's start broke off. Now nothing loads by
  itself while a set is being made. A checker that can't be loaded or gives no answer is asked once more, then the
  next best model is asked. If nobody could check the tasks, they aren't used and the set stays as it was (until now
  they were used "unchecked"). This holds for sets written on the NAS too.
- **The log says what became of a new set**, also when nothing was kept. At 22:35 that day the page gave the reason
  and the log none.
- **Quick check: old "Choosing a tool" marks are renewed.** A model whose Quick check still carries a mark by the
  rule until 5.8.102 (°) is checked again by itself, once.
- **Gaps: the count on the Test page follows every test.** It was only recounted for Quality and Speed results; the
  others showed up after ⟳ Check for gaps.
- **Translate: only results since the model's update count.** After an update, running some directions again made
  the model's older directions count once more for the best three and "Translates".

## What's new in 5.8.105 (NAS agent stays 2.9.42)

- **Gaps: an updated model is run again in every kind of test.** Until now only the Reference, the Quality set and
  the speed pairs were run again after a model update. Now also the Decision, Memory, Reuse, Temperature and
  Translate results: ⟳ Check for gaps counts them by kind, ▶ All gaps now and 🌙 All gaps tonight send them in blocks
  (4 models for Translate and Temperature, 9 for Decision, 8 for Memory and Reuse), and the night's own Gaps sends
  one such job a night when nothing else is open. Each is tried once per version of the model. Translate runs in
  the languages the model's results are in; Memory covers every kind of model, not only chat models.
- **Three questions to your Tiiny, asked once.** For parts that are planned (a disk clean-up, a notice of TiinyOS
  updates, Tailscale for those without WireGuard), the app asks the Tiiny once per TiinyOS version what it answers
  to three read-only requests. Nothing on the Tiiny changes. The log gets only the answer's shape: field names and
  kinds of value, no texts, addresses or names.

## What's new in 5.8.104 (with NAS agent 2.9.42)

On 24 December an image made during a Reference test on the NAS cost both: five answers were lost, the image broke off.

- **A NAS test makes way for the phone.** While you use the Tiiny (an answer, an image, a reading), a running test
  waits before its next question, model or grade; the queue says "paused: the phone is using the Tiiny". It goes on
  once the phone has been quiet for 5 minutes, and no longer unloads a model you are using.
- **What was lost is asked again.** If a test's model is unloaded meanwhile, the test loads it again when the Tiiny is
  free and asks the lost question, run or grade once more, up to five times in a test. Temperature, Memory and Reuse
  start the model they were on again.
- **⇅ Unload & load says when the NAS is at work.** "Not enough NPU room" names the running job and what unloading
  means for it. ■ Unload did already.
- **Nothing stays behind after a stopped test.** A model still loading at that moment was overlooked and stayed on the
  NPU, where it took the room of your own models.
- **Taken out of the queue means deleted.** The NAS agent's log said that answers "are kept"; it now says that they go
  with the job.
- **Quality sets: the image kind.** A new Quality set gets a task with an image the app draws afresh for it (a number
  and a row of red squares and blue circles; the answer needs both counts). The app checks it; a model that doesn't
  see images isn't asked. A set now has 13 checked tasks. 11 of 12 models read the Reference's image right on 24 Dec.
- **Temperature test: "Reading again" is about the long conversation.** Since 5.8.101 the line showed the last task,
  a short one, so it said "0 of 600" where the long conversation was read again at 99%.
- **Decision test list: signs for the notes.** The NPU share stays; "classifies" is now 🔀 and "too big" a !, both
  explained under the list, so a long name keeps more of its letters.

## What's new in 5.8.103 (with NAS agent 2.9.41)

What the first full round of tests on 5.8.102 showed.

- **Decision test: the missed questions.** 📊 Statistics, Share and the log now name each question a model got wrong,
  with the depth expected and the one given. Noted from the next test on (on the NAS from agent 2.9.41). "Too big to
  keep loaded" is now "too big for a decision model": it also stood on models you do keep loaded, such as a helper.
- **Choosing a tool, marked fairly.** The task asks for the arguments beside the tool's name; a model that puts them
  into a block of their own, as models are taught to call tools, lost 5 points with every value right. Both are
  right now, in the Quick check, the Reference and the Quality sets. A wrong tool, city or date still costs. The
  answers of earlier tests aren't kept, so their marks stay and carry a ° until the model is tested again.
- **The Service column knows the TiinyOS version.** It said "?" in the Memory, Reuse, Temperature and Translate
  statistics: only Settings → About read the version, and the next start forgot it. The app now asks at its start,
  after a restart of the Tiiny and every six hours, and remembers it; the NAS agent notes it with each test. Earlier
  results get their version where it was the same before and after them, also by the System tests still in the log;
  the others keep the "?". The automatic Temperature test no longer waits for a visit to About.
- **Last three tests: the test's own time.** When only a grader's own answers were graded again, the whole test
  moved to the time of the grading. It now keeps its own. A test moved before stays where it is.
- **Marks stay visible in the model menus.** A long name is cut with "…", what stands after it no longer is: * and
  🎛 (Temperature), 👍 (Quality, Speed), "loaded only" (Memory), the NPU share and notes (Decision).
- **Memory statistics: 🏆 only for a measured model.** Under Really, a model that was only loaded could win with 0%.

## What's new in 5.8.102 (NAS agent stays 2.9.40)

Four things that didn't have to wait for the next test results.

- **Model menus keep to the left.** The lists of models to tick in the tests covered the whole screen. Every
  drop-down menu is now at most as wide as the model menu in Create and Chat (330 dp), so the page stays visible
  beside it; a longer name is cut with "…". In the Temperature test's list, "· own values" is now a * and
  "· 🎛 split works" a 🎛, both explained in the key under the list.
- **The best two of the hardest test.** The writer of a new Quality set, the model that checks it and the graders
  come from the hardest test that has results for at least two models: the newest Quality set, else the one
  before, else the Reference. Before, the newest set with any result decided, so a new set tested with one model
  hid all the others, and a new set went unchecked on 23 Dec. Task by task stays as it is: a task is written and
  graded by the model best at it, and checked by the second best at that task.
- **✦ New Quality set needs two tested models.** With fewer, the buttons are greyed out and say to run a Reference
  test of the models you want results from.
- **A result from before a model's update decides nothing.** It is still shown, and the test still says it is out
  of date, but the model has no place in the ranking that picks writers and graders until it is tested again. In
  the Translate test such a model is marked "(older version)" in the statistics and loses its place among the
  best three; the test now carries the same "Out of date" line as the others.
- **Quality sets: four more kinds the app checks.** Choosing a tool, no tool fits, staying on task, and not in the
  text, each with fresh content for every set, as the Reference has them. A Quality set now has 12 checked tasks
  instead of 8; an existing set gets them at its next renewal. The tool call was there already (the booking
  task). The image kind follows once a run has shown that the drawn image is read.

## What's new in 5.8.101 (with NAS agent 2.9.40)

The rest of the test rework, and two things the first day of 5.8.100 showed.

- **Quality test: an image to read.** A new checked task in the Reference and the Quick check: the app draws an
  image with a four-digit number and a row of coloured shapes, and the model adds the red squares to the number.
  A model that doesn't see images isn't asked it and has no grade for it, so its average rests on the other tasks.
  Quick check is now 14 tasks, the Reference 18. Models tested before get the task with their next Quick check or
  Reference run; they are not sent again by themselves.
- **New Quality set: checked before it is used.** The writer now sees how the models did on each kind last time,
  so it knows which tasks have become too easy. Then the best other model works the new tasks through: a task
  that can't be answered, or whose rubric has a wrong answer, isn't taken, and the task before stays. The log
  says what was checked and why a task was left out.
- **Temperature test: a longer task.** Beside the small sum, a task with four steps and an explained answer, asked
  the same three ways. The report counts the right answers per way, and 📊 Statistics has the new columns Longer
  task, Split, task and Right.
- **Speed test: how fast a long prompt is read.** The repeated-start check has measured the first word after a
  long text since 4.8.0; now 📊 Statistics shows it as Long prompt, with Main reads and Helper reads in
  thousands of characters a second. Results from before show the wait only: the text's length wasn't kept.
- **A second test for now is queued on the NAS** behind the one it is running, instead of being refused with
  "The Tiiny is busy". Its result comes into the app when it is done.
- **"NPU memory with no model loaded: 11.3 GB" no longer appears** when that figure belongs to a model loaded in
  the same second: the model list gets a moment to catch up before the line is written.
- **NAS agent 2.9.40:** the image task, the second model's check, and the Temperature test's longer task.

## What's new in 5.8.100 (with NAS agent 2.9.39)

What the first full night of tests showed, put right.

- **The Memory test's results count for the room reckoning** when the model was measured alone and at work. Until
  now a result without a reading of the empty NPU was held back, and the Tiiny gives no such reading, so nothing
  counted. 49 models measured this way agree with their registered share within a point; HiDream-O1-Image-Dev takes
  34% where it registers 23%. The results you already have are taken at the first start, without a new run.
- **Loaded only doesn't count.** A model that was only loaded, not put to work, keeps its registered share: several
  of those read 0.0 GB.
- **Unlimited-SVG gets a drawing to make** in the Memory test. It was asked a chat question, which it refuses.
- **The grader's own translations** go to the best other model of the Translate table when the Quality test names
  no second grader. So the grader gets a mark that counts.
- **Spanish hard case:** "Ojalá Luis hubiera venido antes…". Without a name the sentence can mean "I" as well as
  "he", and a right translation was marked down. Only that text's marks are taken out of the statistics.
- **A translation the grader gave no mark** is asked again by itself, once.
- **"Stopped loading" no longer guesses.** When the Tiiny dropped a load without a reason, the app said the model
  "may not run on this Tiiny" before the Tiiny's own log had answered. Now it waits for that log, and when the
  log says the model was pushed out by another load, the app says nothing is wrong with the model.
- **NAS agent 2.9.39:** no loading back between two jobs that follow at once (the models come back after the
  last one), and the second look at a translation without a mark.

## What's new in 5.8.99 (NAS agent stays 2.9.38)

The Quality test covers more of what models are used for.

- **Four new tasks with one right answer,** checked by the app, in the Reference and so in the Quick check:
  **Long document** (a harbour's log of about 25,000 characters; the answer needs four entries far apart, one of
  them a correction), **Choosing a tool** (three tools, and a date to work out), **No tool fits** (the answer is
  NONE) and **Conversation memory** (a booking that changes over several turns). The Reference has 17 tasks now,
  the Quick check 13.
- **Your kept results stay,** but they lack the four new tasks, so their averages rest on fewer tasks than a new
  result's. A model whose newest Quick check or Reference lacks them counts as not tested yet: the automatic Quick
  check (Test automations, if on) tests those models again whenever the Tiiny is free. Run the Reference again
  for the models you compare.
- **The Quality set** gets two of them with fresh numbers each time (long document, conversation memory).
- **A new prompt for writing a Quality set.** The writer builds each task in two steps: what a good model gets
  right (up to 6 points), and one further demand only the best meet (7 to 10). It has to solve its own task and
  put the worked answer in the rubric.
- **Not in this version:** a task that reads an image, a second model checking the writer's tasks, and the
  changes to the Speed, Decision and Temperature tests.

## What's new in 5.8.98 (NAS agent stays 2.9.38)

- **A longer log.** The app keeps the newest 3,000 entries, also across a restart (1,200 in memory and 1,000 across
  a restart until now: a full day of tests ran past that). The Logs page shows the newest 1,500, and Share sends
  those. Picking a kind or searching reaches the older ones too; a line at the end says when more are kept than
  shown.

## What's new in 5.8.97 (with NAS agent 2.9.38)

The Translate test after its first runs: fairer, repeatable, and with literary prose.

- **Each model runs alone on the phone too.** On the NAS a model was alone on the Tiiny; on the phone only as much
  was unloaded as it needed, so it ran beside eight others (89% of the NPU, the grader at 97%). Now everything is
  unloaded for it, and your models are loaded back at the end.
- **The same translation every run.** Translating and grading go out with a fixed seed and temperature 0. Two runs
  of one model had turned the same Czech idiom into two different German sentences.
- **English, level 2:** "Hey Tom, could you…". English "you" didn't show that the message is among friends, so a
  formal translation was marked down for a choice the model couldn't know.
- **German, level 2:** "Du" and "Dir" with a letter's courtesy capitals. It is still the informal you; the key
  says so.
- **A direction a model graded itself doesn't count.** It is shown ("itself"), but it stays out of the table's mark
  and of "Translates". One model had led the table on two directions it had marked itself.
- **Level 5, literary prose,** in 11 languages: Chinese, Dutch, English, French, German, Greek, Italian, Japanese,
  Portuguese, Spanish and Swedish. Two or three sentences by an author long out of copyright (Goethe, George Eliot,
  Stendhal, Manzoni and others), taken letter for letter from the Project Gutenberg e-book named in ⓘ, old spelling
  included. It tests whether the voice arrives. Its marks have their own column and stay out of the mark that
  decides "Translates".
- **No prose yet** for Arabic, Czech, Hindi, Korean, Polish, Russian, Turkish and Ukrainian: no passage could be
  checked against a source from here. Those languages run with four levels.
- **The Translate statistics start afresh once,** because texts changed and old marks don't compare.
- **The log's "From the NAS" line** carries the whole Translate result, not only its heading.
- **Estimates** start from the first runs' figures (about 2.5 s a translation, 15 s a direction's grading).
- **NAS agent 2.9.38:** the fixed seed and temperature 0 for the Translate test; needed for it.

## What's new in 5.8.96 (with NAS agent 2.9.37)

A new test, and measurements that follow a model's updates.

- **Translate test (Test → Translate test).** Which models really translate well, measured on your Tiiny. Pick the
  models, two to five of Translate's 19 languages, and a grader. Each model translates four short fixed texts per
  language in every direction between them (five languages: 20 directions, 80 translations a model), with the
  Translate page's own prompt. Then the grader marks each translation from 0 to 10 against a key: what must be
  right. The grader's own translations go to the best other model by quality, where one is known.
- **Four levels, rising:** Plain (every fact there), Everyday message (tone, not word for word), Idioms and figures
  (meaning over words), and the hard case of each language (German compounds, English understatement, French false
  friends, a Japanese subject left unsaid, Chinese four-character sayings). ⓘ shows every text of your languages
  and its key.
- **Unreviewed texts are marked (~):** the idiom and hard-case texts in Arabic, Greek, Hindi, Korean, Turkish and
  Ukrainian weren't confirmed by a speaker or a second source. Their marks count; the table says which directions
  they are.
- **"Translates" now means something.** In Models and the Store it marks the best three of the test's table (📊
  Statistics, By model). Until a model has a result, every chat model carries it, as before. The Translate page
  still offers every chat model.
- **Runs on the NAS agent or this phone, now or 🌙 Tonight,** like the other tests, with a time estimate that
  learns from each run. The log holds each direction's marks, and what a model wrote where a mark is 4 or less.
- **Not in this version yet:** the fifth level, literary prose, follows as its own version. Recommendations don't
  use the table yet.
- **A model's measurements start afresh when it was updated.** The updated Qwen-Image-2.1 makes an image in 133 s
  where the version before took 205 s; old and new runs mixed spoil every estimate. When the Tiiny lists another
  version of a model, that model's timings, test durations, learnt memory share, learnt steps and job time start
  afresh, and the log says so. Other models keep theirs. Test results stay; they are marked out of date as before.
- **Once, at the first start of 5.8.96, all kept measurements start afresh,** because none had its model's version
  with it: 📊 Timings is empty, estimates fall back to rules of thumb until a model has run again, and the learnt
  memory shares come back with the next Memory test (🌙 Tonight suits it). Test results and statistics stay.
- **NAS agent 2.9.37:** runs the Translate test, and starts a model's loading times and memory figures afresh
  when it was updated (once for all at its first check).

## What's new in 5.8.95 (NAS agent stays 2.9.36)

A new tool in Create.

- **Vectorise (Create → Image → Vectorise).** An image redrawn as a drawing made of shapes (SVG): sharp at any
  size and editable in a drawing program. Pick an image and start; a logo or diagram takes seconds, a detailed photo
  can take minutes, one image at a time. The result shows in the Gallery as an image, filed under Vectorise; under
  it, **Open SVG**, **Save SVG** (to Download) and **Share SVG** handle the drawing itself. Advanced: **Exact** (the
  same image always gives the same drawing), **Varied, low** (for diagrams, charts and plans) or **Varied, high**
  (for photos). Needs an SVG model from the Store (baidu/Unlimited-SVG, 10% of the NPU) and TiinyOS service 0.1.62
  or later. On the phone only; no 🌙 tonight. Start has it too: "Vectorise an image (SVG)", after "Make a 3D model".
- **An SVG model is no chat model.** The Tiiny files it with the chat models; the app no longer offers it for Chat,
  Describe, the helper and the tests.
- The picture of a drawing is made on the phone by a small open-source library (AndroidSVG, Apache 2.0), new in the
  app with this version.

## What's new in 5.8.94 (NAS agent stays 2.9.36)

Two things from Tiiny's developer pages.

- **Image sizes, steps and reference images as the Tiiny says them.** The app read an image model's sizes and its
  limit of reference images out of the model's description text, and knew its default number of steps only after
  a first image. It now asks the Tiiny's image service when the Create page shows the model: Shape and Resolution
  offer the sizes it lists ("sizes the Tiiny lists"), "model default" shows the number of steps, and an editing
  model takes as many reference images as the Tiiny allows. What it said is kept; the description stands in for a
  model the Tiiny hasn't answered for. The time on the button is reckoned as before.
- **The Tiiny's own word on a chat answer that failed.** Each chat request carries an id; when an answer fails,
  the app fetches what the Tiiny's log holds for it and writes it into its own log. Those lines can contain text
  of your request, so only warnings and errors are taken, at most 8, each cut to 200 characters, and they are
  left out of a 🐞 bug report (which goes to GitHub).

## What's new in 5.8.93 (with NAS agent 2.9.36)

A repair: TRELLIS.2 made no 3D model.

- **3D with TRELLIS.2-4B failed at the texture stage on every run** ("Invalid replacement mesh_glb: Is a
  directory"), with and without the simplify step. That stage accepts an edited model as an option; the app filled
  the option with the shape's inner data, which is a folder on the Tiiny and no model file. An optional model
  input is now filled only from a result that really is a model file. Hunyuan3D-2.1, whose stages require a model
  that the stage before names otherwise, gets it as before.
- **Polygon budget:** its line says that "Full" skips the simplify step.
- **Memory test:** the reading after a load is taken as soon as two readings agree (about 3 s more per model;
  5.8.92 waited 12 s, on a misreading of a log). A model that takes its memory only at work, like Qwen-Image-2.1,
  rightly shows 0.0 GB after loading.
- **The log's first line** names the NAS agent's version after every start of the app (it was missing until the
  unlock check or the System test had run).
- **NAS agent 2.9.36:** the memory test's reading, as above.

## What's new in 5.8.92 (with NAS agent 2.9.35)

Four things from Tiiny's developer pages and the first working memory tests.

- **Memory test: the reading after a load.** It was taken 3 s after the load and could be too early (Qwen-Image-2.1:
  0.0 GB then, 7.4 GB seconds later). The figure is now read every 3 s until two readings in a row agree, not
  before the fourth reading (12 s) and for 33 s at most. On the phone and the NAS. A model's test takes about
  10 s longer for it.
- **A question no longer waits behind the app's own afterthoughts.** Follow-up suggestions and the summary of a
  long attached file are sent at low priority when they run on the chat model itself: the Tiiny breaks them off
  for your next question. With a helper loaded nothing changes: they run on it, beside the chat model. Broken off
  means: no suggestions or summary for that turn.
- **A full queue is said as one.** When the Tiiny takes no more images (10 may wait per model), videos (16), or a
  second song or 3D task, the app says so with the Tiiny's words and how long to wait, where the Tiiny says it.
- **3D: is the Tiiny free?** Asked once before the first upload (TiinyOS service 0.1.61 or later; earlier ones
  don't have the request and the upload goes ahead as before).
- **NAS agent 2.9.35:** the memory test's reading after a load, as above.

## What's new in 5.8.91 (with NAS agent 2.9.34)

The memory test measures.

- **Memory test: why it measured nothing, and the fix.** With no model loaded the Tiiny's status lists no NPU at
  all, so there is no memory figure for the empty NPU (22 Dec 2026, on the phone and the NAS alike, for 30 s and
  more). The test waited for that figure and never loaded the model. It now loads the model alone and reads then:
  the figure is everything on the NPU with only this model loaded, and 📊 says so in the result's note. Such a
  result is shown, but the app doesn't reckon with it when it makes room: what the NPU holds beside the model would
  count for every model (d3-lite alone 5.1 GB, all six small models together 6.2 GB). Where a Tiiny does report
  its empty NPU, that reading is taken off as before and the result counts.
- **Its progress line** says "reading the NPU's memory" (it stayed on "unloading"), and a reading that fails is
  written to the log once, not every 3 s.
- **Timings: no false alarm for small models.** Loads are counted in whole seconds, so 2 s for a model of 1 s was
  "twice its usual". A load now counts as slow only if it is also 5 s over the model's middle.
- **Speed test:** with pictograms only, the stop button shows "after this step" while such a stop is pending.
- "1 run", not "1 runs".
- **NAS agent 2.9.34:** the memory test as above.

## What's new in 5.8.90 (with NAS agent 2.9.33)

Fixes from the first day with 5.8.89.

- **Runs on, in every test.** Decision, Memory, Quality, Reuse check, Speed and Temperature each have "Runs on":
  NAS agent or This phone, remembered per test. Until now a set-up NAS agent took every test and the phone couldn't
  be chosen. It starts on NAS agent, as before; 🌙 tonight is the NAS's either way.
- **Memory test: it measured nothing.** Its first reading, 3 s after the NPU was emptied, got no figure, on the phone
  and on the NAS alike, and the test said only "The Tiiny doesn't report its NPU memory". Why the Tiiny gave none
  then isn't known yet. The reading is now asked again for up to 30 s, and the test and the log say what came back.
- **The time on Create's buttons with pictograms only.** "Generate · about 3 min" lost its time together with its
  word; the time now stands beside the pictogram. For images, songs, loops, transcripts, video and 3D.
- **Timings: the NAS's loads all count.** Loading back after a test and a making job's load are timed too, and to
  the second (the agent asked every 5 s, so a 2 s load read as 5).
- **Temperature test:** its "On the NAS" line stands above the start button, as in the other tests.
- "1 model checked", not "1 models checked".
- **NAS agent 2.9.33:** the memory test's reading and reason, and the loading times, as above.

## What's new in 5.8.89 (with NAS agent 2.9.32)

A second new test, and times that are kept and used.

- **Reuse check (Test → Reuse check).** How much of a long prompt the Tiiny doesn't read again when the next request
  begins the same: what keeps a long chat or a project quick. Each ticked chat model is asked two short questions
  after the same notes of about 20,000 characters; the result is the share of the prompt reused and the seconds of
  both requests. It is the Temperature test's measurement, run alone. On the phone or the NAS, now or 🌙 tonight.
- **Timings (Test → Timings).** The app now keeps how long things take on your Tiiny, per model: loading, reading,
  chat answers and images, the newest 30 successful runs each, from the phone and (loading) from the NAS agent.
  Until now a load's seconds went to the log and nowhere else. 📊 shows runs, middle and quartiles.
- **Estimates from it.** An image's time on its button is the model's own ("about 3 min 20 s") once it has made
  one; before, it is the rule of thumb as ever ("~"). "Loads in …" and the tests' estimates use the measured
  loading time. A job for the NAS learns its time per model, no longer one average for all image models.
- **Does tonight fit?** The NAS queue says how long tonight's jobs take together and how long the night shift is,
  and warns when they won't all fit.
- **A note when a run is clearly slow.** With 3 to 7 runs: more than 1.5 times the model's middle. From 8 runs:
  above the upper quartile by 1.5 times the distance between the quartiles, and at least 20% over the middle. For
  loading, chat answers and images. A slow run stays out of the figures; three in a row become the new usual.
- **Making room among equals.** Your order stays: the helper, the decision model, the largest first. Among models
  of the same NPU share (by name until now) the one quickest to load again goes first; one never measured after
  the measured ones. On the phone and on the NAS.
- **NAS agent 2.9.32:** the reuse check; its loading times kept and told to the app; the same rule among equals.

## What's new in 5.8.88 (with NAS agent 2.9.31)

A new test, measured times, and one start for every test.

- **Memory test (Test → Memory test).** What a model really takes of the NPU's memory. Each ticked model in turn,
  alone on the NPU: everything unloaded, the model loaded, its smallest request twice. The memory is read empty,
  loaded, at work (every two seconds, the highest reading counts) and after. On the phone or on the NAS, now or
  🌙 tonight. Video, 3D and music models are left out unless you tick them; they and transcription models are
  measured loaded only, as no small request can be sent for them. Why: on 21 Dec Qwen-Image-2.1 (registered 52%)
  left the reading unchanged when it loaded and stood at 18.9 GB while it made an image.
- **What is learnt counts.** Where a model takes clearly more than it registers, the app reckons with what it took:
  when it makes room, and in the NPU's total. The model's card shows it under Measured. Ordinary use adds to it:
  while a model alone is at work, the app notes how far the memory rises, and so does the NAS agent.
- **Times that are measured.** Every estimate on the Test page is now the sum over the models you ticked, from what
  each model's tests really took, on the phone and on the NAS alike, and it says how many of them are measured
  ("6 of 8 models measured"). Until now fixed sums took every model for the same: a Quality set of 12 models was
  said to take 2 h 46 min and took 6 h 1 min and 6 h 29 min. The NAS queue says the same as the page. Until a
  model is measured, the figures come from the jobs in the logs of 14 to 21 Dec. 📊 Statistics shows how long a
  decision, temperature, memory and speed test took. Clearing a statistic keeps the times.
- **One start for every test.** Decision, Memory, Quality, Speed and Temperature begin the same way, as the
  Temperature test did: what it does and how long above, the wide ▶ with 📊 and ⓘ beside it, 🌙 Tonight under it.
  The Decision test's button follows your Labels setting (it always showed its words). ⓘ is the line icon
  everywhere (it stayed filled in the Decision, System and Temperature tests, and in two other places).
- **The VPN isn't asked for at home.** With the phone just awake the app took home for away and asked WireGuard
  for 41 seconds, though it had reached the Tiiny after one. It now looks again before every further ask and stops.
- **Classify shows how likely each level of a Score question is,** as for a Pick one question.
- **Clear history is said in the log,** for each statistic. A statistic that can't be read is kept aside, not
  treated as empty.
- **NAS agent 2.9.31:** the memory test; what each model's decision and temperature test, each pair's speed test
  and the grading took; the memory seen while a model worked for the agent.

## What's new in 5.8.87 (with NAS agent 2.9.30)

The Test page tidied before the new tests come, and three small things from 21 Dec.

- **"Which model for what?" names no models and no figures any more.** It named Qwen3.8-27B, Qwen3-4B-Instruct and
  speeds measured weeks ago. It now explains the two kinds of chat model and points to 👍 in Models and to
  📊 Statistics for what your own tests measured.
- **The start buttons of the Quality and Speed tests follow your Labels setting,** as the other tests' do.
- **One time estimate for a speed test.** A single pair said "runs × 2 minutes", a batch "runs × 3 + 2 a pair". Both
  now use the second: the one measured figure (6 pairs in 73 minutes on the NAS, 20 Dec) is nearer to it.
- **One dash for "not measured"** (—) in copied lines, the Decision table, the recommendations and the System test.
- **System test ⓘ:** Token count says what it reads (the Tiiny's own count), and ⬆ names the NAS agent too.
- **"Statistics keeps the newest 400 results",** not "History keeps every test".
- **✦ New Quality set with no results yet** says what a tap would write; the button stayed lit with nothing said.
- **Temperature test:** the long-task values in its texts come from the profile itself, not from fixed figures.
- **A retried speed-test request keeps its "Speed test" label** in the ⏳ window.
- **Translate → Photo, Reading model:** the reading models (OCR) first, then the chat models that see images under
  a heading of their own.
- **The protected embedding model's card** no longer advises deleting and reinstalling it, which the app doesn't offer.
- **NAS agent 2.9.30:** its log says by which route an image came (streamed or plain).
- **Classify:** the log holds the Tiiny's raw answer to a score question, to settle which scale it answers on.

## What's new in 5.8.86 (with NAS agent 2.9.29)

A small update before the Test and Recommendations rework: a Stop for automations on the NAS, loading beside a load,
and what Tiiny support told us on 21 Dec.

Stop and loading:
- **■ Stop for an automation running on the NAS** (agent 2.9.29), as on the phone: nothing of it is kept, nothing
  is pushed, and models it unloaded come back. Its open question to the Tiiny is closed at once; the rest ends at
  the next step, a wait for its model's load included. A run its schedule started shows on its card too, with ■ Stop.
- **"Not enough NPU room" says when a model is still loading.** On 21 Dec it offered DaisyRose-27B-Turbo while it
  loaded, and agreeing broke the load off twice. Now it says so and offers ⏳ Wait: the load finishes first (up to 4
  minutes), then the app asks again.
- **▶ Load waits for a load under way** before it asks for room (Models and Create), as a job's loading does since
  5.8.85. A toast and the log say for which model.
- **Work beside a load is said in the log:** a request that starts while another model still loads (both are
  slower meanwhile). Only loads this app started are known.
- **Unloading an Always ready model by hand is said in the log too:** it switches Always ready off for that role.
  On 21 Dec d3-lite stayed out after 15:50 for this reason, and only a toast had said it.

What Tiiny support told us (21 Dec):
- **Interrupt says what it does:** it ends chat answers only; images, video, OCR and 3D go on. The buttons and
  windows said "every task".
- **■ Stop of an image ends it on the Tiiny:** the Tiiny went on making an image whose request was closed. Create's
  Stop now unloads the image model (only that ends it) and loads it again; a NAS image job does the same on Stop now.
- **Unlimited-Ocr reads a very tall image in parts.** It refused 318×1023 (30 tiles, 3,377 tokens over its 3,072)
  with only "Request failed", and read 318×400. An image more than twice as tall as wide (a long screenshot) is now
  cut at gaps between lines into parts of that readable shape; any other image goes whole, as before. The shape rule
  is reckoned from those two figures of Tiiny support, not confirmed by them.
- **Automation questions on the NAS are streamed:** the Tiiny cuts an answer asked for in one piece after 10 minutes.
  "Backend fail" just after a load is asked again after 5, 10 and 20 s, as before.
- **NAS images say why they failed:** they go by the streamed route first, the only one that gives the reason
  ("upload TCIM tensor failed" and the like). Whatever the streamed route answers, the plain route is asked before
  a job fails; if both fail, the streamed route's reason is the one said.
- **An earlier NPU fault isn't shown as a current one.** The Tiiny keeps the last fault in its status until it
  restarts (the PCIe fault of 16 Dec still stood on 21 Dec). The statistics panel says so in grey; the red warning is
  for a fault that happens while the app watches. The Tiiny's clock (8 hours ahead after a start) no longer decides.
- **The Store's newer shares are reckoned with:** an installed model keeps the share recorded at install
  (Qwen3-Embedding-0.6B 1%, the Store 2%). Room is reckoned with the larger, and the card says "the Store now
  lists 2%"; reinstalling picks it up.
- **A bare "Request failed" on a nearly full NPU says so,** with the measured memory and what to do (Parakeet
  answered so; some models take memory per request).
- **Images, video and 3D carry the app's name,** so the token list no longer counts them as "no name given".

## What's new in 5.8.85 (NAS agent stays 2.9.28)

Step 3: the edges of the home network, what the app says about your data, and four things from the log of 21 Dec.

From the log of 21 Dec:
- **Days in the log.** An entry shows only its time of day, so a log over three days could not be told apart.
  Activity → Log now shows a heading where the day changes (Today, Yesterday, Sat 19 Dec) and keeps the day of the
  top entry at the top right while you scroll. A shared, copied or analysed log carries a line per day
  (`== Sat 19 Dec 2026 ==`), for chosen entries too.
- **Your own Stop is no "dropped" load.** Improve prompt was stopped while its model was loading; the app unloaded
  the model, and the log then said the Tiiny had stopped loading it and offered Make room. Only the Models page
  knew of its own unloads. Now every unload the app sends is known for a minute, a job's too.
- **Room is made after a load under way.** The helper was loading when a job made room 7 s later. Its share already
  counted as taken, but it could not be chosen to go, so five small models went instead. A job now waits for a
  model that is still loading (up to 4 minutes in all; the log says so), then decides by the one room order.
- **"Unload & load" is said in the log.** Agreeing in the window "Not enough NPU room" unloaded a model with no
  line saying who did it or why. The log now names the model, the one it made room for, and that you chose it.

The edges of the home network:
- **Code's preview: live connections only to sites you allowed.** Loads from the web were asked about per site, but
  an encrypted WebSocket did not pass that check and could go to any site. It is now refused unless the site is
  allowed for previews; a refused one is asked about above the page, like a load.
- **The look-alike Wi-Fi check knows IPv6.** A home address given as an IPv6 number was not compared with the
  phone's own networks. The Tiiny's dashboard reading (port 9109) now passes the same check and the same route.
- **The night check and the WebSocket test** use the route to your home network that the rest of the app uses, and
  the night check tries the Tiiny's second address too.
- **Save to phone removes an image's hidden details** (place, device, the prompt some models write into the file)
  where the file can be cleaned, as sharing does.
- **A file that asks for the app's tools is flagged for Code's and the automations' tools too** (delete_file,
  read_email and seven more). Only Chat's ten were named.

What the app says about your data:
- Welcome no longer says "nothing goes to a cloud": the models run on your Tiiny, and web search, email,
  calendars, pushes and updates go only where you set them up. About → Your data now also lists calendar links,
  Hugging Face (the recommendation review) and the sites a previewed page may use.
- Connectors says what the NAS agent is sent, in full (calendar links, the ntfy address and token, and the
  settings it works by), and that a push with its text goes through the ntfy server you name.
- Code says a previewed page loads from and connects to the web only at sites you allowed.
- Small wordings: no fixed "1,000 searches a month" for Tavily, no "30–60 s" for every load, no "once is usually
  harmless" for an NPU fault; the SSH hints name no single app and say where SSH is switched on for a Ugreen NAS.

Smaller:
- **A stored secret the phone can't open can be forgotten.** Since 5.8.84 an emptied field keeps such a secret, so
  one that stayed unopenable could not be cleared. Connectors now names it and offers Forget (two taps).
- **Saving an automation no longer holds the screen** for up to 2 s (the question to Android whether a run is
  under way is asked off the screen's thread, in order).
- **Search vectors aren't made twice** when the Tiiny names no version for the embedding model for a moment.
- **Deleting a chat: the three buttons stand side by side** (Delete all, Delete marked, Keep all), not one under
  the other.
- The build check for long-press notes had a hole (a note counted when the word stood anywhere near); closed, and
  the one button it had missed (Restore and close) has its note.
- The SSH library (JSch 0.2.26) was checked against its two published faults: neither applies. Terrapin
  (CVE-2023-48795) was mended in 0.2.15; CVE-2026-86231 concerns versions 2.28.0 to 2.28.5 and a part the app
  doesn't use (the app keeps the NAS's key itself).

## What's new in 5.8.84 (with NAS agent 2.9.28)

Step 2 before the test and recommendation rework: nothing is lost without a word. Plus five things asked for on
21 Dec.

Asked for:
- **Deleting a chat asks about what it made.** What a chat's answers made (images, songs, videos, texts) is in the
  Gallery too. A chat with such results now opens a window: the results as tiles, all marked. Tap one to keep it.
  Delete all, Delete marked, or Keep all (only the chat goes). ↶ Undo brings back the chat and what went with it. A
  chat that made nothing is deleted at once, as before.
- **A slider for songs and videos.** While a song, a loop, a voice or a video plays, a slider moves with it; drag
  it to move through it. Left of it the moment now, right of it the length.
- **A video's first frame as its Gallery tile.** The tile code was there, but the phone's own reader gives no frame
  for some formats (the log now says so, once per video). The frame is then taken the first time the video plays in
  the app and kept beside it. So an older video gets its tile once it has been opened.
- **Translate: ⤒ no longer covers ■ Stop.** Until there is a translation, ⤒ sits in the text box above the ✕.
- **Create: ■ Stop right under the button that started the step** (Improve prompt, Suggest tags, Write lyrics,
  Auto-transcribe), not down at the run button.

Nothing lost without a word:
- **Connector secrets survive a lost key.** When the phone can no longer decrypt a stored secret (calendar link,
  NAS token, ntfy address or token, mail accounts), saving the Connectors form wrote the empty field over it. It
  now stays unless you type a new one.
- **An unreadable run history is kept aside** (a copy beside it, and a log line) before the next run writes a new
  one over it.
- **Backups: 600,000 rounds** for the password (PBKDF2-HMAC-SHA256, the figure OWASP gives; 210,000 before).
  Older backups open as before. A file asking for over 2,000,000 counts as damaged (5,000,000 before).
- **Notifications keep their own numbers.** The system test's notice shared one with the "NPU above" alert, so
  each replaced the other. "Done" notices started at 100 after every start of the app and could replace one still
  on screen.
- **"Only SearXNG" holds on the NAS for every search,** and automations there ask at low priority (agent 2.9.28).
  An automation's question broken off for one of yours is asked again every half minute, for up to 10 minutes.
- **Said now, silent before:** a locked encrypted chat can't be renamed; a sound that won't play (with why); a
  refused microphone in Chat; a dictation that reached 20 minutes (it stops and is written out); fewer images made
  than asked ("2 of 4 made"); a run started on the NAS that showed no result in 16 minutes.
- **Kept now, lost before:** the pages already read when a later page of Read text fails (the result says where it
  ended); a half-copied repository no longer leaves a folder behind.
- **Code waits like Chat:** while the Tiiny can't be reached, a request is ⏳ Queued and goes out once it answers.
- **Automate:** an automation edited while it runs is no longer queued twice; ↶ Undo queues only the changed ones.
- **A song's progress is its own:** another song under way on the same model no longer shows as this one's.
- **Gallery:** a chat answered on the NAS is filed under Text with its own chip (it was under Image → Describe).
- **Project search:** a file's vectors are kept under the embedding model and its version, so an updated model
  reads the file again. Vectors kept until now are taken as the current version's.
- **Small:** an audio file whose decoding stands still for 20 s is given up (it could turn for good); the newest
  twelve "not home" Wi-Fis stay, not twelve by chance; a damaged stored steps or cfg value no longer closes the
  image page; leftovers of deleted song previews and of NAS tests taken out of the queue are removed.

Fits learnt from failed starts (decision A of 21 Dec):
- Per model the app keeps the most free NPU memory at which its start failed for lack of memory (the Tiiny's own
  reason, "Failed to load model from memory"). When a job then loads it into that much free memory or less, the
  first model in the room order goes out first, and comes back after the job. A start that works at that level or
  lower clears the entry. The NAS agent does the same for loads the Tiiny dropped.
- The free memory is asked of the Tiiny at the moment of the load (the app's last reading could be from before
  the models that made room went out). The model that goes first is held out for 45 s, so Always ready doesn't load
  it straight back; the retry step from 5.8.76 holds the room too.
- **Deviation:** this acts for jobs (Create, tests, helpers), which make room by themselves anyway. The Load
  button and Always ready only learn and clear; they unload nothing unasked. The window with ↻ Make room stays.

Checked, no change needed: the night shift with From and To on the same hour is said on its page since 5.8.44, and
the NAS treats it the same way.

Left out: a paused update download is still resumed as a plain download. Whether the Tiiny needs it resumed as an
update isn't known; it needs one test (pause an update, resume, send the log).

- Update the NAS agent to **2.9.28** (Automate → Connectors → Set up NAS, step 5).

## What's new in 5.8.83 (with NAS agent 2.9.27)

Step 1 before the test and recommendation rework: stopping, and making room.

- **■ Stop where there was none.** A translation (reading a photo, listening, translating), the helper steps in
  Create and Chat (tags, lyrics, Improve prompt, a clip's text, dictation), 🛠 Make it anyway in a chat, and a run
  started with ▶ Run now on the phone in Automate. Each asks first. Nothing of the stopped step is kept; models
  unloaded for it are loaded back. ♻ Make more is a question, not a job, so it has nothing to stop.
- **Stop while the Tiiny is busy.** A request the Tiiny answers with "busy" is tried again after 5, 10 and 20 s.
  That wait didn't look at Stop: a stopped Create job was sent after it and could end as done. Stop now ends the
  wait within a quarter of a second, and the request isn't sent again.
- **⏳ Interrupt asks while the NAS runs a job.** It names the job and asks in a window, as Unload does; before, two
  taps ended the job's answer without a word.
- **Making room puts back what it took out.** When a second model refused to unload, or the Tiiny's answer failed
  half-way, the models already unloaded stayed out. They are loaded back before the failure is said. The same for
  3D with a cut-out: what went out when the 3D model came back in is put back at the end.
- **The decision model never goes while the helper stays,** also with a helper smaller than d3-lite (app and NAS).
- **A song for 🌙 Tonight is made the way its model needs.** On 21 Dec a YuE2 song planned while YuE2 wasn't loaded
  failed ("config field preview_seconds is not supported"): unable to ask, the app took every model but AceStep
  for one with preview and resume. Now only SongGeneration counts as that, and the NAS asks the Tiiny itself once
  the model is loaded.
- **3D:** a task the Tiiny no longer has (after its restart, say) is said after three answers, not asked for
  another five minutes.
- **Seed:** a kept seed shows 🧷 in the Advanced line (it still showed 🔒), and its label says "kept", as its
  button and the legend do.
- **Wording:** "Needs the NAS agent (Automate → Connectors)" in two places that said "Settings → Automate".
- **Small:** thinking mode is no longer asked anew with every answer for a model the Tiiny lists without it. "No
  room for … tokens" is no longer concluded from a lost connection or a busy Tiiny, and the log keeps what the
  Tiiny said. After ■ Stop with a NAS job running, the log no longer states the stopped answer as the cause.
- **From the review of 5.8.82:** an update written in parts no longer writes over the kept "set before"; the set
  before is the newest set, not the set of the newest result; a failed night job sent again counts once.
- **Not in this version:** learning from failed starts which models fit together. Its design needs one decision
  first.
- Update the NAS agent to **2.9.27** (Automate → Connectors → Set up NAS, step 5).

## What's new in 5.8.82 (with NAS agent 2.9.26)

Two things from the night of 20 Dec.

- **The Quality set before stays in the statistics.** Two night tests (12 models and 1) were sent at 18:22 for the
  Quality set made at 12:44; at 18:26 a newer set replaced it, and their results showed in no table (only under
  "Last three tests"). Quality statistics now show a table for the set before the current one too, titled "(the set
  before)", with its time when both carry the same day. Only the last one before: older sets stay stored, out of the
  tables. Results of a set replaced before this version show as well; its tasks are named as in the current set.
- **The night's report counts every job that finished** (NAS agent). The phone brings a finished night job in and deletes it
  on the NAS. When it did so before the night's end, the agent's report counted that job as nothing: on 20 Dec two
  jobs finished, the agent said "0 job(s) finished", and neither the "Night shift" push nor its report in
  Automate → Results came. The agent now notes each night job when it ends and reports from that note. A job you
  take out with ✕ still isn't counted. The results themselves were never lost: they were on the phone.
- NAS agent 2.9.26 came with this version.

## What's new in 5.8.81

Five small things. The NAS agent stays at 2.9.25.

- **Chat and Code: a gap under the top row.** The list began right under the model menu; it now keeps the same
  small gap (4) as tables do.
- **The ntfy address is stored encrypted.** It was the one connector entry kept in plain text, and on a public
  server its topic is all that guards the pushes. An address saved by an earlier version is encrypted the first
  time the app reads it. A backup carries it with the other secrets, so a restore on another phone keeps it.
- **Buttons.** The four quick edits (Create → Edit image) each have their own long-press note; they all said the
  same. The project window's "Add files" is built like the other buttons, so it follows Settings → Labels; with
  pictograms only, "New chat" and "Add files" keep a word each, as both carry ＋.
- **Speed test: the repeated start reads a longer text.** Twelve notes of the trip chat instead of four: 19,167
  characters, about 4,800 tokens at four characters a token (1,600 before). That is over the 4,000 tokens from
  which, by the statistics' own text, Qwen3.5, 3.6 and 3.8 keep a chat, so the check can show reuse for them. The
  4,000 itself is not measured by me. Each result names its size ("19k characters"); results from before are not
  comparable with new ones. The check takes longer: the text is read fresh once per model. On the NAS the agent
  gets the text from the app, so it needs no update.
- **README.** Where the Tiiny's routes come from (Tiiny's developer pages where they describe one, community
  projects for the rest); that the phone tells the alerts when the agent has been silent for 3 minutes; and what
  travels unencrypted inside your home network (the API key, the unlock password, chats and images), which
  WireGuard encrypts on the way home.

## What's new in 5.8.80

Wording, and two things found in the log of 20 Dec. The NAS agent stays at 2.9.25.

- **One word for one thing.**
  - *System test each night* is the switch's name; its guide page, its report row and its notification said
    "Nightly System test", "Morning check" and "Night check: n problems". All four say System test each night now.
    (The NAS's own "night check" is another thing and keeps its name.)
  - *🔔 Alerts*: Telemetry's chip, its text, its shared summary and the guide said "Alarms".
  - *Stop*: "Wait for it, or cancel it" and "Cancelling…" are "stop it" and "Stopping…", as the red ■ Stop.
  - *page*: "see the Models tab", "see the Activity tab", "in the Chat tab" are "page".
  - *Thinking depths*: sentences say Medium ("like Medium", "never less than Medium"); the short forms Mid, V.high
    and Man. are only on the slider's scale and in the line of rooms, from one list (the line said "Manual").
- **Figures put right.**
  - Speed: "about 10 to 15 tokens a second on a 27B model" in the three places that said 10 or 15; 16k of thinking
    room take 20 to 30 minutes, 128k 2 to 4 hours. Mixture-of-experts models: 1.5–2.3× faster, by the same figures.
  - The speed test's repeated-start text is about 1,600 tokens (6,400 characters, counted); the ⓘ said 10,000.
- **Texts that no longer fitted the app.**
  - The project window named the old rule for its search model; it is the one Always ready keeps.
  - Load ahead: the guide says, as Settings does, that Automatic never unloads a model.
  - The welcome tour's Stop step no longer says "everything that makes something".
  - Two sentences carried the day of a test of mine ("on 17 Dec"): out.
  - Share this chat: the guide says that a message that is only an attached file is left out too.
  - README: ⤒ ⤓ in Chat; What's new as it works; the agent README's "never unloads another".
- **NPU memory: no old figure given as new.** The app kept the last figure the Tiiny measured, without its time.
  With nothing reading the Tiiny (the app in the background, the Tiiny restarting), the log's line gave that old
  figure for the new set of models: "44.1 of 47.9 GB" for six small models 17 minutes after the large ones were
  unloaded. The figure has its time now. The line waits up to 30 s for one measured after the change and
  otherwise says "not measured since this change". What decides (a load tried again after a failed start, the
  text for a dropped load, a failed read) uses a figure of the last minute or none.
- **Queue titles:** a part of a new Quality set was titled "… · for fresh1797767079709 · …". The app remembers
  which set a part's job belongs to itself; the title names the tasks and the writer.
- Six files ended in a heading with nothing under it: removed.

Still open then, not wording: the repeated-start text (1,600 tokens) was shorter than the 4,000 tokens from which, by
the app's own statistics text, Qwen3.5, 3.6 and 3.8 keep a chat (longer since 5.8.81).

## What's new in 5.8.79

Spacing: less empty space, and the same distances on every page. The NAS agent stays at 2.9.25.

- **No empty band between rows of chips.** Android's design library reserves 48 for every control, whatever it
  draws; a chip draws 32, so wrapped rows of chips stood 16 apart plus their gap (measured on a screenshot of
  Activity: rows 102 px apart for chips 68 px high). The app now reserves 32, a chip's own height. The same band is
  gone around switches, tick boxes and text buttons (48 to 40 a row). A tick box or a round choice, drawn 20, still
  gets 32 to hit.
- **One table of distances** (Space.kt) for the whole app: a page's margin, a card's margin, the gap between
  controls, between lines that belong together, and between sections. Before, pages had margins of 16, 12 and 10
  and gaps of 4, 6, 8, 10 and 12. Tall layout: 12, 12, 8, 4, 12. Square layout: 8, 10, 6, 4, 10. They scale with
  Size of everything. The build refuses a distance written as a loose number.
- **Size of everything: Extra small** (0.75), under Small.
- **Activity: the top scrolls away with the log.** Fixed, it left a tall phone one line of log with every chip
  shown. It is the list's first entry now; ⤒ twice brings it back. The bar of chosen entries (Analyse, Copy, Share)
  stays in place.

Not changed: the height of buttons themselves (40, chips 32), the title bar, the status bar and the bottom bar.

## What's new in 5.8.78

The second of three versions from the reading of every file: signs, links, orders, dates. The NAS agent stays at
2.9.25.

- **Links carry an arrow.** A button that opens another page of the app has → in front, whatever Labels says: Open
  the queue, Go to job, Set up, Continue in chat, Open the log, Gallery and Create more, the steps under an error,
  Analyse in the System test, Open Settings. ↗ stays for what leaves the app (Open GitHub) or comes into it (shared
  from another app). With "Pictograms only", Tonight and Open the queue no longer look alike (🌙 and → 🌙). The
  build refuses a link button without the arrow.
- **Signs of their own** where one sign had unrelated meanings: Restart the Tiiny 🔄 and Restore a backup 📥 (↺ is
  now only "back to the standard": A–Z, a Sampling value); Unload & load ⇅ and Pull request ⇥ (⇄ is only Swap the
  languages); Write lyrics 🎼 (✍ is only Note); the seed kept 🧷 or new each time 🌀 (🔒 🔓 are only encrypted
  chats); the Translation model type has Translate's sign (🌐 is the web); the Gallery's order ↕ (📅 is the weekly
  backup). Each has its line icon and its row in the legend.
- **Excel dates, times and percentages** are read as their cell's format means them: 2026-09-01, not 46266; 3:30,
  not 0.14583333333333334; 12.5%. Plain numbers stay as stored. One reader, so in Chat, Read text, Translate and
  project files alike.
- **Orders:** a result card's buttons A to Z (Copy, Delete, Save to phone, Send to chat, Share), as in its full
  view. Quality test → Tasks: Quick check, Reference, Quality set (rising complexity, a named exception to A–Z).
  Automate → Runs on: NAS agent, This phone.
- **Dates on screen follow the phone's language** everywhere now (5.8.11 began it): the Gallery's headings, the
  Test page's lines, the statistics' "When", a model's statistics, the Telemetry graph, chat history, automations'
  results. What is written into the log or a shared text stays English.
- **The log's kinds all have a chip:** four lines were filed as "App" and two as "Connection", kinds no chip showed.
  They are Device and VPN now.
- **System test:** an older NAS agent shows ⬆ (works, an update is out), not ✗. The hint for a newer app names the
  button as it is, Update app.

## What's new in 5.8.77

The first of three versions from the reading of every file of the app and the agent (20 Dec): the real faults.
The NAS agent stays at 2.9.25.

- **Update asks first,** as a download does, in all four places (a model's card, the Store, the updates window,
  Update all). It shows the versions, what the new one needs and what is free, by the Tiiny's own check
  (`GET …/update`, which changes nothing), and what an update costs: the Tiiny removes the installed version first,
  the model can't be used until the new one is there, and a loaded model is stopped. Where the Tiiny says there is
  no room, Update is greyed and says why. Update all asks once for the list and leaves out what has no room.
- **The Tiiny's refusals of an update are said as they are** (the store not reached, the model gone from the store,
  a version this Tiiny can't run, no room): the installed version stays. Before, a "no longer in the store" went on
  to other routes. An answer that says the old version is removed but the download couldn't start is no longer
  taken for a started update.
- **A two-tap button says what the second tap does,** whatever Labels says. With "Pictograms only", Interrupt,
  Unload all, Clear and the others showed a bare ⚠ after the first tap. The question may take two lines.
- **A stop is a stop:** a Create job you stopped shows "Stopped by you", not a red error card with Try again.
- **The look-alike Wi-Fi check covers an address typed as a name** (tiiny.lan): it is looked up and checked by the
  number it stands for. Only numbers were checked before. Numeric addresses are unchanged.
- **Switching App lock off always asks the phone's unlock** where the phone can ask. Where the question couldn't be
  put on the screen it switched off unasked; now it stays on and says so.
- **"Make more with it?" after a long wait:** if another job had the Tiiny for 30 minutes, putting the models back
  went ahead and then cleared that job's "busy" mark, so a second job could start on top of it. The mark is left.
- **Read text reads .xlsm, .docm and .ppsx like .xlsx, .docx and .pptx:** an .xlsm came without its numbers and a
  .docm without its footnotes (the fault 5.8.28 repaired for the plain formats).
- **Said aloud:** "this model doesn't speak that language" was remembered for good. It now holds for that version of
  the model and of TiinyOS; after an update the model is tried again.

## What's new in 5.8.76 (with NAS agent 2.9.25)

From the review of the whole app and agent ("Slytherin", 19 and 20 Dec): each rule checked against the code.

- **Every chip says what it is.** A long press names the chip and what it does: the six filters in Models (all six
  shared one note), Learn in Code (it showed Ask's), Photo, Speech and Text in Translate (they had none), the tool
  filters in the Gallery, and Can make things, Keep chat model, Suggestions and Web search in Chat. A suggestion
  tapped while the chat model isn't loaded says so. The build now refuses chips in a row that share one note.
- **🌙 Tonight says why it is off** when the page itself switches it off (nothing ticked, nothing filled in), in
  seven places. With Labels on "Pictograms only" it showed its word only while it was off; it follows Labels now.
  The step and guidance sliders in Create image, the Console's buttons and the reset arrow in Sampling say why too.
- **A failed load, tried again the right way.** A job's model that doesn't load was tried once more with the
  biggest other model unloaded, whatever the reason. Now only when room can help: its start failed for lack of NPU
  memory, or it hung until the wait ran out. Not when you unloaded it yourself, the Tiiny refused it for another
  reason, or the connection was lost. What goes is the first in the one room order that takes 10% of the NPU or
  more: the helper first, as everywhere. The NAS agent (2.9.25) does the same.
- **No load for a model that is loading already,** in every place (5.8.75 did this for the Load button). A job
  whose model is loading waits for it; before, a model counted as loaded the moment the Tiiny listed it.
- **The look-alike Wi-Fi check covers every connection.** The live NPU feed, streamed speech, the feed look and
  Unlock connect by themselves and carry the key. They now wait for your answer to "Is this home?" as every other
  request does. A feed that opened again on such a network, before the next routine check, had sent the key.
- **Alerts when the NAS agent is silent:** the phone stayed quiet for as long as it had once learnt that the agent
  tells the alerts, also with the NAS switched off. Now, when the agent hasn't answered for 3 minutes, the phone
  tells them until it does. One log line each way.
- **Telemetry follows:** the open graph reads again by itself (once a minute for the last hour). The status bar's
  temperature is fetched every 15 s while the NPU works, the agent's own pace (20 s before).
- **Models:** Types stands at the right edge, apart from Installed and Store, as Connectors does in Automate: it
  isn't a third list, it narrows both.
- **A to Z:** the voice choices and music kinds in Create, the draft actions and the languages in Chat, the
  languages in Translate, and Code's project menu.
- **Narrow screens:** the Console's title, the Gallery picker's and each backup's date keep their width; buttons
  that don't fit go on the next line. The narrow-screen test also runs with Labels on "Words only".
- **Smaller things:** Thinking on Auto writes a log line when the decision model gave no answer in 5 s; the Tiiny's
  load route is asked again after an hour, not only after a restart; the feed look runs once per Tiiny and after a
  week, not after every app update; four long grey sentences and a few in the tour are split.
- **NAS agent 2.9.25:** the retry rule above, and the part that runs a job has its own file.

## What's new in 5.8.75

From the second test on a Tiiny (19 Dec, 21:53 to 21:55).

- **A second tap on Load:** when the Tiiny reports the model as running or loading, the app says "already loaded"
  or "loading already" and sends no load. A model the app shows as loading but the Tiiny has dropped is still
  loaded again, as before.
- **Always ready waits after a failed start:** it loaded d3-lite 30 s after two starts had failed for lack of free
  NPU memory, and it failed a third time. Now, whoever asked for the failed load, Always ready doesn't try that
  model again until one of the models loaded then is unloaded, or at least 2 GB more are free. One log line says so.
- **The Tiiny's model log, this load only:** the lines written after a drop are those of the load that just
  failed, found by the Tiiny's own id for it. After an app restart a 49-minute-old failed load was written again.
- The NAS agent stays 2.9.24.

## What's new in 5.8.74

Fixes after the first test of 5.8.73 on a Tiiny (19 Dec, three dropped loads of d3-lite at 96% registered).

- **A failed start is said as one.** The Tiiny's own log showed that d3-lite was not pushed out by another load:
  it failed to start ("Failed to load model from memory"), though the Tiiny had just said it fits, and loaded at
  once with the helper unloaded. All 36 failed loads the Tiiny still had from 7 days were failed starts.
  - The message gives the reason in one line (it was cut mid-sentence after 300 characters of container text) and
    no longer adds that the Tiiny unloads a model that is still loading; that stays for a load really pushed out.
  - The Guide says it too: on a nearly full NPU a model can need more free memory to start than its share says,
    so load small models like d3-lite before the big ones.
- **The Tiiny's model log, once per drop:** only a session that has ended is written, each once. A second drop in
  a row got no lines, because the app had taken the still-running second try for the first.
- **"The newest 200 model sessions looked at"** instead of "200 model session(s)": 200 is one page, not all.
- **Off looks off:** a switched-off button's pictogram is grey, also when it has a colour of its own (the 🌙
  beside a greyed ✦ New Quality set looked active with "pictograms only").
- The NAS agent stays 2.9.24.

## What's new in 5.8.73 (with NAS agent 2.9.24)

Tiiny's developer pages (dev.tiiny.ai, read on 19 Dec 2026) describe what the app had worked out from logs. Where
the app didn't fit them, it is rebuilt.

- **The load stream, read as documented.** It always answers HTTP 200; the outcome is in its events, and success
  is the `success` of the last one, "done".
  - A load the Tiiny refuses (not on the Tiiny, not downloaded, being deleted, not enough NPU memory) is said at
    once with that reason. 5.8.72 took the stream's first event for "accepted", so a refusal stayed silent until
    the 7-minute wait ran out.
  - A dropped load says why: another load pushed it out, it was unloaded while loading, or it failed to start
    (with the Tiiny's `startup_error`, read from the "error" event only: on other events it can be an old one).
  - No refused or dropped load has been seen on the stream yet, and the pages show no example event. The app reads
    the documented fields wherever the Tiiny puts them and logs every such event in full.
- **Why the Tiiny drops loads** is no longer "not known". The pages say: short of NPU memory, a new load unloads
  other models itself, first one that is still loading, then idle ones (the least recently used first), then
  ones that are answering. The messages, the window and the Guide say so.
- **The Tiiny's own model log.** The Tiiny keeps a log of every model start for 7 days, with the reason it
  stopped. After a dropped load the app reads it and writes the stop reason and the last 12 lines to its log (so a
  shared log and 🔬 Analyse have them). Twice a day at most, it lists the loads of the last 7 days that failed to
  start or were pushed out. Read-only; the Tiiny masks request and answer text in these logs itself. What a real
  drop's lines look like hasn't been seen yet.
- **A cut answer is no longer taken as whole.** After a stream has begun, the Tiiny reports a failure as an error
  line in the stream. The app skipped that line, so a broken-off answer counted as finished. It now counts as cut,
  and the line is in the log.
- **The decision model gets 60 s** in the Decision test (30 before); the pages give up to 60 s while an image or
  a video is made. Chat and Code keep their 5 s, after which they go on without a decision.
- **"TiinyOS service".** The version the Tiiny reports (0.1.62) is the TiinyOS service version; TiinyOS on the
  computer has its own (1.x). The System test line, the temperature statistics and the texts say "TiinyOS service".
- **NAS agent 2.9.24, jobs at low priority:** its chat and research jobs send `"priority": "low"`. By Tiiny's
  pages, any ordinary chat request on the Tiiny (yours from the phone or TiinyOS, on any model) then breaks the
  job's answer off at once instead of running beside it; the agent waits 15 to 60 s and asks again, up to 10
  times. Its tests stay at ordinary priority: a measurement shouldn't be broken off. Not seen on a Tiiny yet.
- **NAS agent 2.9.24, the rest:** the same for cut answers in its jobs, its Decision test and its speed test, and 60 s for
  the decision model. Update: Automate → Connectors → Set up NAS, step 5.

## What's new in 5.8.72

- **Loading by the Tiiny's streaming route:** every load the app starts (the Models page, Always ready, jobs,
  Make room) goes by `launch/stream`. Six looks on 19 Dec showed what it sends: events "init", "progress" and
  "done" with a status, a percentage and the fields startup_stage, startup_message and startup_error.
  - When the Tiiny drops a load, the message and its window carry the Tiiny's own reason where it gives one
    ("without giving a reason" until now).
  - A job waiting for its model stops at once when the stream ended without the model running and the Tiiny said
    why; it waited the full 7 minutes.
  - Every event that isn't ordinary progress goes to the log in full, and the first and last event of the first
    load after each start of the app, so the fields are on record. What a dropped load sends hasn't been seen yet.
  - A Tiiny that refuses the route, or isn't reached before its first event, is loaded by the plain route as
    before. The stream has a connection of its own, which "Cancel now" doesn't break.
- **The log keeps 1,000 entries across a restart** (500 before), to hold a busy day.
- **Test → Load stream look is removed:** it was for finding out, and has.

## What's new in 5.8.71 (with NAS agent 2.9.23)

- **Translate, Automatic speaking model:** when the model Automatic picked doesn't speak the language, it tries
  your next Read aloud model (up to two more) instead of stopping with "doesn't speak Dutch". Which model doesn't
  speak which language is remembered, so the next time the pick is right at once. A model you chose yourself is
  not replaced.
- **Code's preview:** the title stands on a line of its own, the buttons under it. With the buttons' words shown on
  a narrow phone the title was squeezed to three letters a line.
- **Test → Load stream look (new, for finding out):** loads one model of your choice by the Tiiny's streaming load
  route and writes what the Tiiny sends to the log, as it came. The route isn't documented; the app doesn't use it
  for anything else yet.
- **NAS agent 2.9.23:**
  - With nothing loaded and nothing running for 11 minutes, the agent asks the Tiiny's status once in 5 minutes
    (the watcher, the alerts and the telemetry row together); each request wakes the NPU. With a model loaded it
    stays once a minute, every 15 seconds while the NPU is busy. Telemetry then has a row every 5 minutes.
  - The Tiiny's clock is no longer trusted for NPU faults: its time stamp only tells one fault from another. How
    old a fault is (the night check), where it stands on the Telemetry graph and whether it happened during a job
    go by when the agent first saw it. A fault standing in the status when the agent starts is said as that.
  - The agent's log says how much of a long prompt (4,000 tokens or more) the Tiiny reused, as the app's does.

## What's new in 5.8.70 (with NAS agent 2.9.22)

- **NAS agent 2.9.22, fewer requests to the Tiiny:** the watcher, the alerts and the telemetry row of one round
  share one status reading (the Tiiny was asked two or three times within a second). The model list is asked for
  with its closing slash: without it the Tiiny answered "moved" and every such request went out twice (38 a day in
  the Tiiny's log of 15 Dec). Update: Automate → Connectors → Set up NAS, step 5.
- **Notes in the status panel:** a long press on a button there shows its note at the top of the panel; the page's
  note at the bottom could lie under a tall panel.
- **The log says how much of a long prompt was reused:** for a prompt of 4,000 tokens or more, one line with the
  Tiiny's own count of reused tokens. Nothing else changes; it is the measurement a later change to the prompts'
  order needs.
- **A check for the build:** a What's new button can only name a place the app can go to.

## What's new in 5.8.69 (with NAS agent 2.9.21)

- **Telemetry at the pace of the load:** while the NPU is busy the NAS agent keeps a reading every 15 seconds for
  every curve (heat, NPU, NPU memory, CPU, RAM, models); it kept one a minute whatever the load, though it read the
  temperatures every 15 seconds already. When the NPU idles it stays one a minute. "Busy" is the rule the
  temperatures are read by: the app says so, a job of the agent's runs, or the NPU was at 10 % or more in the last
  two minutes. The longer views are now thinned by time, so a busy hour doesn't crowd out a quiet day. Needs agent
  2.9.21: Automate → Connectors → Set up NAS, step 5.
- **Notes in front of the full view:** a long press on a button in a window over the whole screen (the full view of
  a result, the 3D view, Edit a part of an image, Code's preview with its Console) showed its note on the page
  behind the window, seen only after closing. It shows in the window now.
- **Telemetry's text put right:** it said the agent rests for an hour after three misses; since agent 2.9.12 a miss
  costs only its own reading.

## What's new in 5.8.68

- **Signs:** down a long page is ⤓ now, the mirror of ⤒ (⇓ in 5.8.67). Download, save to the phone and Pull from
  GitHub show a cloud with an arrow down through its base. It is drawn in both pictogram styles; where nothing can
  be drawn (the shared log, a notification) the character ⇓ stands for it. A Code round kept under the old name
  "⤓ Pull from GitHub" is still known as a Pull.
- **The "?" pages:** every model a page names stands in bold. The sentences over 260 characters are split into
  shorter ones (about 75 of them), no fact dropped. Two were also put right: in Chat, "↓ jumps back to the newest
  message" (that button became ⤓ in 5.8.67), and in Translate, "loading it again beside the others didn't help"
  now says "into a nearly full NPU", as the logs of 17 and 19 Dec show.
- **Alerts:** the marks go to the NAS agent once they have rested for 3 seconds, not at every slider let go.
- **Code, a console for the preview** (suggested in issue #13): 📟 Console in the preview shows what the page's
  JavaScript wrote: console.log, warnings, errors and uncaught exceptions, each with its file and line; a red
  number counts the errors. Under the page: 🧹 Clear, ⧉ Copy, and ↳ To the request, which puts the errors and
  warnings into Code's request box (nothing is sent until you send it). The newest 300 lines are kept, only while
  the preview is open, and never in the log. 🌐 Open in Chrome has Chrome's own console, not this one.

## What's new in 5.8.67 (with NAS agent 2.9.20)

- **Alerts for the NPU, beside heat** (Settings → In the background → 🔔 Alerts, "Heat alert" before): one switch,
  three marks. "NPU above x %" tells you when the NPU has been over its mark for a set time without a break (work
  has started); "NPU below y %" when it has been under its mark for that time after it was at or over it (work has
  ended; an idle Tiiny says nothing). Both start switched off; they share one time (15 to 600 s, 60 to start with).
  "Also for my own work" is off to start with: no NPU alert for work this app or the NAS agent started.
- **The NAS agent watches** when it is 2.9.20, set up, and has an ntfy address: also with the app closed, every 15 s
  while the NPU works and every minute otherwise, telling by ntfy. The phone then stays quiet, so nothing is told
  twice. Without it the phone watches: heat as before, the NPU only while the app is open. Settings says which.
- **📈 Telemetry marks alarms:** a "🔔 Alarms" chip; each alarm is a band over the time it lasted, in its curve's
  colour, listed under the graph and in Share summary and Share readings.
- **⤒ ⤓ on long pages:** at the bottom right of Chat, Code, the log, Translate, the results (under a tool, in the
  Gallery, and a long text opened full screen), Automate and the models. One press: one message, entry or result up
  or down (a screen where a page has no parts). Two quick presses: to the top, or to the end. Each shows only while
  there is something in its direction. Chat had ↓ (newest message) and ⤒ with one press each; it now has the same
  pair. A single press acts about a third of a second later, so two presses can be told from one. In Code, after ⤒
  an answer being written no longer pulls the page down.
- **Memory for two reading models,** from the logs of 17 to 19 Dec: GLM-OCR read right when loaded alone or with
  12.8 GB of NPU memory free, and nonsense when loaded with 2.2 GB free, which it kept up after other models were
  unloaded, until it was loaded again; so "load it with at least 13 GB free" (nothing was tried in between).
  MiniCPM-OCR-1.0 read with 4.3 GB free and failed with 2.4 GB; "about 4.5 GB". In the recommendation list and
  Translate's "?" page.
- **System test:** "NAS: night check: the agent didn't say what it can do (NetworkOnMainThreadException)" is fixed:
  the app asked the agent on its main thread whenever its last answer was older than 10 minutes (since 5.8.28).
- **NAS calendar:** cancelled events are left out and declined ones marked, as on the phone; a list cut at 120
  events says so.
- **Update the NAS agent to 2.9.20** (Automate → Connectors → Set up NAS, step 5).

## What's new in 5.8.66

- **Unlimited-Ocr reads only short texts in time.** The Tiiny ends a read on `/v1/ocr` with HTTP 500 "Request
  failed" after about 97 seconds (96 and 97 s measured), while the model goes on working on the CPU. Unlimited-Ocr
  needed at most 62 and 43 s for 105 and 92 characters and never finished a photo of about 600; it failed the same
  alone on an empty NPU (3.0 of 47.9 GB used). So the cause 5.8.65 named, nearly full memory, was wrong, and that
  sentence is gone. A failed read now says how long it took, and after 90 s or more what is known about the limit.
  The recommendation list, Translate's note and its "?" page say the same. PP-OCRv6-Medium stays the recommended
  reading model (the 600-character photo in 8 s).
- **"Loading …" goes once the model is loaded:** what a model is doing said "Reading the photo · Loading
  Unlimited-Ocr" for the whole read.
- **The helper waits for a running job:** it isn't loaded by itself in the middle of a Translate or Create step
  (the step puts it back itself), and the log no longer says "would need another model unloaded: not loaded by
  itself" about a helper that was loading.

## What's new in 5.8.65

- **Update the NAS agent to 2.9.19** (Automate → Connectors → Set up NAS, step 5).
- **One order for making room, everywhere** (your rule of 18 Dec). Until now three orders answered the same question:
  the helper and the decision model last (most jobs, the NAS), first (loading a Create model, a creation in Chat), and
  "the smallest that frees enough". Now, for every job on the phone and on the NAS (agent 2.9.19):
  1. the helper (while on, and not the job's own model);
  2. the decision model, d3-lite, but only when the helper goes out before it; without a helper to go first, it comes
     after the other small models;
  3. the other small models, the largest first;
  4. the main chat model;
  5. what the job itself needs (in Translate: the translating, reading and listening models), only when all of that
     isn't enough. With Chat options → Keep chat model on, the chat model still never goes.
  What isn't needed after all stays loaded. Why the decision model follows the helper: its reload was dropped 3 of 3
  times on 18 Dec when it went back in beside the loaded helper (5.8.64 had unloaded it for Translate's reading
  model), and held 7 of 7 times with the helper out and loaded after it.
- **One order for loading (back):** the small models the largest first (so the decision model before the tiny
  ones), then the main chat model, the helper last. Loading back went the smallest first since 5.8.31, while Always
  ready loaded the largest first; the phone's Load ahead and the NAS agent's follow the same order now.
- **Chat's speak uses a voice model that is loaded:** the one chosen in Create → Voice if it is loaded, else any
  loaded one; only with none loaded the chosen one is loaded. And a model with neither built-in voices nor cloning
  speaks in its own voice, as in Translate (Chat answered "no saved voice" for OmniVoice on 18 Dec 14:10).
- **A failed read says what is known:** the Tiiny's answer, and the memory measured just then. Reading models answered
  HTTP 500 "Request failed" with the NPU's memory nearly full (MiniCPM-OCR-1.0 at 45.5 of 47.9 GB, Unlimited-Ocr at
  44.7) and read with more free; five readings fit that, it isn't proven. The chat route tried after such a failure
  in 5.8.64 is gone: neither model reads there.
- **The config goes to the NAS once**, not twice in the same second.

## What's new in 5.8.64

Corrections after reading the logs of 17 and 18 Dec again, and the code behind each earlier explanation.

- **Registered and measured, each by its name.** The status panel's "NPU memory · 96% used" was the sum of the
  models' registered shares, not memory; beside it the status bar measured 6.2 of 48 GB. The panel now says "NPU,
  registered · 96% registered · 4% left", with "Measured memory: …" under the bar and a line on why they differ:
  Qwen-Image-2.1 and MiniMax-H3-Turbo measured 0.0 GB while loaded and idle (18 Dec 12:04), so some Create models take
  their memory only while they work. The Tiiny lets a model load by the registered share, so "left" is what still fits.
- **A dropped load is said as it is known.** The text no longer says "loaded last into a nearly full NPU… the order
  matters": last-in loads at 96 to 99% also succeeded, and ↻ Make room worked 4 of 4 times for d3-lite and 0 of 2 for
  DaisyRose. It now says the Tiiny gave no reason, that why isn't known, and what has helped. Its two figures are
  named: registered with the model, measured before its load (they read as one: "nearly full (99%…; 41% used)").
- **A drop is said at once when you load again.** When the Tiiny reports a model as not loading that the app still
  shows as loading, the log and a note say it dropped the load (17 Dec 22:30: three loads of d3-lite in 40 seconds,
  each gone again, said only after 51 seconds).
- **Translate: the translating model stays** while a reading, listening or speaking model is let in. On 18 Dec 10:05
  a 7% reading model unloaded DaisyRose (56%), which translated 70 seconds later. Now the decision model or the helper
  makes way first, then the small ones; if nothing else frees enough, room is made as before.
- **A reading model that fails on /v1/ocr** with a fault of the Tiiny's (HTTP 5xx, as MiniCPM-OCR-1.0 did) is asked
  once through the chat route; the log says which one read. Before, that route was tried only when the Tiiny named it.
- **Live speech is switched off per model**, not for all, when the live channel doesn't fit one model.
- **The log names who failed**: "Speaking (MOSS-TTS-Nano-100M) failed: …" instead of "helper failed: …". System test:
  "NAS: night check: the agent didn't say what it can do" now gives the reason.
- The NAS agent stays at 2.9.18.

## What's new in 5.8.63

- **The refused saved voice, repaired**: 5.8.62's fallback to the model's own voice never ran. It looked for
  "HTTP 400" in the error's text; the app's error reader gives the Tiiny's own words where the answer has some
  ("voice_clone requires only reference audio…"), and those hold no status. The speech request now keeps the status
  it got, and the fallback goes by that (400 or 422). The check's test uses the Tiiny's real answer of 18 Dec 10:57.
  In Translate and in the chat's speak.
- **One row under a translation**, A to Z: Copy, ▶ Play again (once something was said), 🗣 Say aloud, Share. In
  5.8.62 the last two stood in a second row below.
- The NAS agent stays at 2.9.18.

## What's new in 5.8.62

- **🗣 Say aloud under every translation**: says the translation that is there, without translating again, with the
  Speaking model chosen at that moment, so the model can be changed and the same text heard again. With Speaking
  model on Off it speaks as Automatic does: Off now means "not by itself".
- **A refused saved voice no longer stops the speaking**: MOSS-TTS-Nano says it clones, but refuses the saved
  recording ("voice_clone requires only reference audio…", 18 Dec). Such a model now speaks in its own voice, a 🗣
  line under the translation says so, and the app remembers it for that model. In Translate and in the chat's speak.
- **Live speech is read as TiinyOS 0.1.62 sends it** (pieces named `audio_data`): until now no piece was ever played,
  the app waited the whole speaking out (36 s on 18 Dec) and then asked for the file again. Now it should be heard
  while it's spoken; the whole-file way stays as the fallback. Only the channel's first message was seen in a log,
  so this is tried on the next use.
- **The log**: the live channel's first answer is logged by its fields' names only (with values, the spoken text and
  a piece of audio were in it); why a translation wasn't said is logged too.
- **Models → Update all** shows no number beside ⟳ any more with pictograms only: the ⟳ badge and the window's rows
  already say it.
- The NAS agent stays at 2.9.18.

## What's new in 5.8.61

- **Translate says the translation aloud** (a third step, for Photo, Speech and Text): a new row "Speaking model"
  with Off (as before, and the setting it starts with), Automatic (a loaded Read aloud model, else the recommended
  small one) and your Read aloud models. After the translation appears it is said, up to 3,000 characters, in the
  voice saved in Create → Voice where the model takes it, else the model's own. ■ Stop ends it; ▶ Play again under
  the translation repeats it. A model that doesn't speak the language (MOSS-TTS-Nano's list has no Dutch, Hindi or
  Ukrainian) says nothing, and a line under the translation says why. The spoken file is not put
  into the Gallery.
- **The recording time shows everywhere, as "■ 0:12"**: in Chat (before "■ 12s") and in Translate → Speech, Create →
  Transcribe, both recordings of Create → Voice and the style reference of Create → Song. There the time stood in
  the button's word, so with Labels on "Pictograms only" only ■ was left.
- **Six more buttons show what their word carried, with pictograms only**: Update all (⟳ 2), Download missing (⇓ 3),
  Pull request (⇄ and the branch), Move it (↻ and the address), What's new's Open (→ and the page), and under a chat
  answer ↻ ×2 for "Again with more room" against plain ↻ for "Ask again". With labels on, nothing changes. A new
  check in the build refuses a button with a sign whose word carries something changing without such a tag.
- The NAS agent stays at 2.9.18.

## What's new in 5.8.60

- **Update the NAS agent to 2.9.18** (Automate → Connectors → Set up NAS, step 5).
- **The NAS reads a tool call that comes as text** (agent 2.9.18; the phone since 5.8.43): now and then the Tiiny
  passes a model's request for a tool on as words (`<tool_call>…`) instead of as a call. An agent on the NAS, and a
  Chat job's lookups, now carry such a call out; before, the run ended with the call as its answer. Only a complete
  call of a tool that was offered counts; anything else stays as it came.
- **Unreadable tool arguments are said to the model** (agent 2.9.18): it is asked to send the call again. Before,
  the tool ran with nothing and the model was told about a missing search term.
- **⋯ marks a Quality answer that stopped at the task's length limit**, on the phone and on the NAS: a model that
  doesn't think, or one asked again without thinking, has only the task's own room. Such an answer is graded as it
  is (as before); the mark tells half an answer from a poor one. Under the table, in the shared text and in the
  legend. Results from before carry no mark.
- **Emails on the NAS: the sender's name against its address** (agent 2.9.18): the NAS's agents and processes now
  get the same sentence as the phone's (since 5.8.44): say where a name and its address don't fit.

## What's new in 5.8.59

- **Read text: PP-OCRv6-Medium is the recommended model** (before: GLM-OCR). On 17 Dec GLM-OCR, loaded beside a
  chat model, answered photos with thousands of characters of one syllable, or not at all on a full NPU; it read
  correctly only when loaded alone into an empty NPU. PP-OCRv6-Medium read the same photo in 5 seconds beside the
  loaded models, at 72% and at 96% full, and takes 1% of the NPU. Install it from the Store; Always ready and
  Translate's Automatic then take it where the recommended model is used. A choice of your own stays.
- The NAS agent stays at 2.9.17.

## What's new in 5.8.58

- **↻ Make room, the window:** a short text of its own (what was dropped, how full the NPU was, which model makes
  way) that scrolls if it must, and two buttons. 5.8.57 put the whole log line into it: too long, cut off, with
  loose signs. The button was called "Make room and load".
- **No second swap after a failed one.** If the Tiiny drops one of the two models again, the app says so and names
  the sure way (■ Unload all, then load again). On 17 Dec each failed swap offered the next, and two models changed
  places twice.
- **No other page loads a model during the swap.** Translate's Automatic started its model in the second the swap
  loaded the large model back, and the Tiiny dropped that one. Such a load now waits until the swap is done; a load
  by hand says so.
- **A reading of nonsense isn't translated.** After several dropped loads on a full NPU, GLM-OCR answered photos
  with about 9,000 characters of the same syllables. Read text and Translate now say the reading model returned
  nonsense, and what helps: ■ Unload all, then try again, so the reading model loads first into an empty NPU
  (loading it again beside the other models did not help).
- **Read text notes a model's route as soon as the Tiiny names it,** and asks a noted model only once. In 5.8.57 it
  was noted only after the answer, so a reading that got none asked the wrong route again.
- **A colour of its own for every loaded model:** twelve colours in the status panel's NPU memory bar and list.
  With six, the seventh model started over, and two of eight loaded models shared a colour twice.
- **The NAS waits for readings and translations too.** A helper's job with its models already loaded did not count
  as "the phone is using the Tiiny", so the NAS could start a job under it: on 17 Dec a test began 19 seconds into
  a reading and unloaded the reading model.
- The NAS agent stays at 2.9.17.

## What's new in 5.8.57

- **Update the NAS agent to 2.9.17** (Automate → Connectors → Set up NAS, step 5).
- **May unload other models, on the NAS too** (agent 2.9.17): an agent or process with the switch on makes room
  for its model and loads yours back when it's done, also when it fails. Nothing is unloaded while the phone or
  an answer has the Tiiny; that run fails and says so.
- **The agent names its image and video requests,** so the ⏳ window can show them as the NAS agent's. Whether the
  Tiiny takes the name on these routes is not documented: if it refuses, the agent sends them without, as before.
- **"The Tiiny's NPU restarted"** is what the agent's note says when only the NPU restarted after a fault; "The
  Tiiny restarted", with its hint about a locked Tiiny, is kept for a Tiiny that was away.
- **The Tiiny's other address is tried after 8 seconds** when the first doesn't take the connection, not after the
  request's whole time limit.
- **A dropped load on a nearly full NPU: the way out is the order.** Measured on 17 Dec: nothing stays behind in
  the NPU's memory. A model loaded last into a nearly full NPU can be dropped although it fits: the mid-sized
  helpers (d3-lite 3.1 GB, Parakeet 2.0 GB, GLM-OCR 1.7 GB) five times out of six, the tiny ones and the large
  chat models never. The same models load when the dropped one goes in first.
- **↻ Make room and load:** a dropped load on a nearly full NPU opens a window with that one button. The helper
  makes way if it is loaded (your main chat model stays), else the largest loaded model; the dropped model is
  loaded, then the other one is loaded back. Once per model until it has loaded; ✕ Not now leaves everything.
- **Always ready loads its largest model first,** down to the one that takes next to nothing, so the ones the
  Tiiny drops when they come last go in while there is room.
- **The message judges the NPU as it was when the load began.** A model unloaded before the drop was noticed made
  a full NPU look half empty, and the app said the model "may not run on this Tiiny".
- **The measured memory has a line of its own,** a few seconds after each change. Read at the moment of the change
  it was still the old reading ("no model … 11.3 GB used").
- **Read text remembers the route a model wants.** GLM-OCR refused the first route on every photo before the app
  asked the right one; now it is asked there at once.
- **The image preview keeps a model's step count across starts,** so the first image after a start is no longer
  refused once and asked again.
- **■ Unload all goes out once.** A second request while the first was under way listed a model as failed.
- **May unload other models, on the phone:** nothing is unloaded while an answer is being written or something is
  being made; that run fails and says so (as on the NAS).
- **Night jobs find the Tiiny's other address too** (agent 2.9.17): connecting has the same 8 seconds there.

## What's new in 5.8.56

- **Temperature test:** 🎛 Apply temperature settings and 🌙 Tonight stand in one row, A to Z (Tonight was on a
  line of its own above). The NAS agent stays at 2.9.16.

## What's new in 5.8.55

- **Loading by hand reckons with the real share.** Since 5.8.49 the app's own loading counts
  flux-3-image-klein at about 36% of the NPU, not the 22% it registers; loading on the Models page did not. So
  Qwen-Image could be loaded beside it into an NPU about 111% full, and its images failed ("load hmm model
  failed"). The swap question now counts the real share and says so.
- **The lists show the real share:** a model that takes more than it registers reads "22% · really about 36%" on
  its card and in the status panel, whose total and bar count the real share. (A copy installed anew from the
  Store may register 36% by itself; then nothing is added.)
- **Nothing loads into room being made.** Always ready and the helper wait while a model is loading or while room
  is being made for one. Before, Always ready put its model back in the second the room was free, and the model
  you asked for then didn't load.
- **A dropped load on a nearly full NPU is said as that:** "clear the memory: Unload all, then load the models
  again", and that the same models loaded together before, when they did. Before, it read as if the model might
  not run on this Tiiny. A helper model the Tiiny drops is now reported too.
- **Measured memory in the log:** each "On the NPU now" line has the memory the Tiiny measures beside the
  registered fill, so memory left behind by unloaded models would show.
- **A final image error is shown at once,** with the Tiiny's reason and, where it points to a full NPU, what to
  do. Before, the app asked a second way, which took six minutes to fail for the same reason.
- **Translate waits its turn again** while another job has the Tiiny, also with its models loaded (as before
  5.8.54). Started beside an image, a translation got no answer for 10 minutes and the image suffered too.
- **⏩ asks first:** Send now, Start now and Translate now open a short question before starting beside a running
  job (it may time out, and slows that job); ⏳ Keep waiting leaves it in the line.
- **✦ New Quality set and 🌙 Tonight are greyed out** while a tap would write nothing; a long press says why, and
  the line under Writer says it once. They light up when a task is due, or with a Writer and Whole set chosen.
- The NAS agent stays at 2.9.16.

## What's new in 5.8.54

- **Translate keeps its result** for each of Photo, Speech and Text when you look at another page and come back,
  and a translation that finishes while you are elsewhere is kept too.
- **Translate, Automatic:** loaded models are used: a chat model translates, a loaded Read text model reads a
  photo (else a loaded chat model that sees images), a Transcribe model listens. With no chat model loaded, the
  recommended one is loaded for the job. A photo in which the model finds no text says so, and the log notes how
  much the reader returned.
- **Translate beside another job:** with its models loaded, a translation starts at once beside a running job.
  Only one that has to load a model waits for the job to end (a load during another model's work upset the NPU
  on 16 Dec).
- **Model menus in Translate** mark loaded models ● and the others ○, as Chat and Code do.
- **May unload other models:** a switch on each agent and process with a model of its own. On: it makes room for
  its model and loads yours back when it's done. Off (as before): it fails and says so. For automations that run
  on the phone; on the NAS it needs NAS agent 2.9.17, which is not out yet.
- **⏳ and the NAS:** the model a NAS job is using gets ⏳ from the job's own progress line (a model being tested
  showed none, its grader did); an automation the app started on the NAS shows as "NAS agent: Agent: name is
  running" instead of "the Tiiny doesn't say what".
- **↗ Go to job** sits left of ■ Interrupt and also closes the status menu, which stayed open over the page.
- A queued video counted in frames shows its length ("5.2 s · 124 frames") in the night queue.
- The NAS agent stays at 2.9.16.

## What's new in 5.8.53

- **↗ Go to job** under each job in the window a tap on ⏳ opens: it opens the page that job runs on (Create, the
  chat, Code, Translate, Test, Automate, or the night queue for a job of the NAS) and closes the window.
- **Agents and processes that run on the phone** show there by kind and name: "Agent: Morning briefing is running",
  "Process: News is running", with the step they are at. (5.8.52 left them as "a chat request".)
- **Translate: choose the models.** Translating model, and Reading model for a photo, Listening model for speech.
  Automatic is how it chose before; a model chosen here that isn't loaded is loaded for the job and your models go
  back afterwards.
- The ⏳ window's title no longer cuts a long model name in mid-word: it wraps after the name's hyphens.
- Confirmed in a log: Hunyuan3D-2.1 with a face limit and texture runs through (5.8.52's export fix).
- Not in this build: a NAS job's line doesn't say whether it is an agent or a process.
- The NAS agent stays at 2.9.16.

## What's new in 5.8.52

- **⏳ working says on what.** The app only knew what its chat-style requests were for. A video or 3D model was
  listed for the seconds of its start, not while it rendered; an image with preview not at all; so the window
  repeated the Tiiny's own entry ("a program without a name: API", "tiinyremote"). Now every job the app starts
  (Create's tools, a chat's tools, Translate, dictation and the other helpers) is listed for its whole run with
  what it's for and how far it is: "This app: Video: Singing cat on a sofa · rendering, 50% · for 3 min 55 s".
  Chat, Code and the tests said theirs already.
- **A NAS job shows with its progress** also when the Tiiny lists its work without a name (the agent's video,
  image and 3D requests carry none): the window asks the NAS for its running job.
- **⏳ shows at once** when the app starts work on a model; before it waited for the Tiiny's report, which came up
  to a minute late for an image.
- **3D with Hunyuan3D-2.1:** 5.8.51 handed the export stage the newest result of any name, which after the texture
  stage was the material: the export failed with "Is a directory". It now gets the model (the simplify or shape
  result). Shape, simplify and texture ran in a log; export is untested with this fix.
- Not in this build: automations that run on the phone still show with a general word ("a chat request").
- The NAS agent stays at 2.9.16.

## What's new in 5.8.51

- **3D with a face limit (Hunyuan3D-2.1):** the simplify stage was refused with "Missing stage input 'mesh'": the
  app passed a stage's result on only under the name the Tiiny gave it. A stage that asks for a "mesh" now gets
  the newest model whatever it was called, and the log says for every stage what it asks for, what was sent and
  what it returned (names only). Untested on a Tiiny: if it is refused again, those lines say why.
- **3D with texture (TRELLIS.2-4B):** 5.8.50's second way was the one the Tiiny takes (confirmed in a log); the
  texture stage is now asked that way from the start, where the model lists the shape's geometry as optional.
- The video player's log line names the video's format beside the decoder.
- The NAS agent stays at 2.9.16.

## What's new in 5.8.50

- **Videos show their image.** MiniMax-H3-Turbo's clips (stored as AV1) played black with their sound in the app,
  while the phone's own gallery showed them. The app now plays videos with its own player (Media3) and its own
  buttons: a video starts by itself, silent; a tap on it pauses it or plays it on, as do ⏸ Pause and ▶ Play at its
  bottom left; 🔇 switches the sound on. A tap no longer closes the full view: ✕ does. If a phone can't play a
  video's format the app says so, and the log names the decoder used. The .apk grows by the player.
- **Video: Format, then Resolution, then Length.** Square, Tall or Wide as the model offers them, then 480p or
  768p; the size in pixels follows and is shown. Length shows seconds with the frame count ("5.2 s · 124 frames"),
  from the 24 frames a second the model states.
- **Save to phone in the Gallery:** in a result's full view, and for several marked results at once. It was only
  on the result under Create.
- **3D with texture (TRELLIS.2-4B, its package of 9 Dec):** the Tiiny refused the texture stage ("export_options
  and geometry_artifact require export=true"). The app now asks again in the two ways that message allows (without
  the shape's geometry; then texture and export in one) and logs which one the Tiiny takes, with what the model
  lists for the stage. Untested on a Tiiny: if both are refused, the log holds the answers.
- The NAS agent stays at 2.9.16.

## What's new in 5.8.49

- **Video: the length as a frame count.** MiniMax-H3-Turbo (its package of 11 Dec) counts a clip in frames and
  refuses a start that names seconds alone, whatever their number: 2 s, 5 s, 8 s and 5.8.48's lengths with decimals
  all failed. The app's request had not changed since 2.0. The Tiiny's own description of the model lists the frame
  counts each size takes (124 to 192 at 480p, 124 to 362 at 768p, in steps of 17); Length now offers those, read
  from that description. Nothing says how a start names the count, so the first time the app asks one way after
  the other ("frames", "num_frames", then a form as Tiiny Studio sends it) until one isn't refused, keeps the one
  that works for the model, and logs the Tiiny's answer to every start in full. This is untested on a Tiiny: if all
  three are refused, the app says so and the log holds the answers.
- **flux-3-image-klein reckoned at about 36% of the NPU.** Tiiny support measured it: registered at 22%, it holds
  about 35% from its first image on, and the Tiiny checks fit by the registered share. That is why an image beside
  a chat model failed at 97% and other loads were dropped. The app now reckons with 36% when it picks a model
  beside the chat model, makes room, and decides whether the helper or an always-ready model fits; the log says so.
- **Square sizes are called Square**, and the frame rate shows only when the model states it (24 fps was shown for
  every model).
- The NAS agent stays at 2.9.16.

## What's new in 5.8.48

- **Video: the lengths a model takes.** The app offered 2, 3, 5 and 7 s for every video model. MiniMax-H3-Turbo
  now takes only 124 to 192 frames in steps of 17 at 832 × 480 (5.2 to 8 s at 24 fps), so every length failed at
  once ("MiniMax package supports 124..192 frames…"). Length now shows what the model takes at the chosen size, with
  a line saying so. For another model or size the four lengths stay; when the Tiiny refuses one and names what it
  takes, the app keeps that and the lengths change to it. A length that isn't a whole number of seconds is sent
  with three decimals.
- **Two sizes with the same name** ("Wide 768p" twice) show their pixels.
- **The log holds what a video model says of itself**, once per start of the app, in full.
- The NAS agent stays at 2.9.16.

## What's new in 5.8.47

- **Chat: images in the model's own sizes.** Chat asked every image model for the same sizes (landscape 1024 × 768,
  portrait 768 × 1024, wide 1024 × 576). flux-3-image-klein returned an image of pure noise for 1024 × 768, without
  an error, and proper images at 1024 × 1024 and 1152 × 896. Chat now works the size out as Create does: from the
  sizes the model lists, else in multiples of 64 at about 1024 × 1024 pixels (landscape 1152 × 896, portrait
  896 × 1152, wide 1344 × 768). The log names the size asked for.
- **Quality test: a task written anew rests until the automatic renewal.** A task whose new writer didn't come top
  on it was written again at the next tap, each time with a round of answers by every model (Summary, twice in one
  day). It now rests for 30 days, the time between automatic renewals; the line under Writer names it and the date.
  A writer you pick with Whole set on still writes everything.
- **The automatic renewal counts from the last renewal.** A set renewed task by task keeps its date, so once it was
  30 days old it counted as due again after every renewal. It is now due 30 days after the last one, whole or by
  a task.
- **♻ Make more with it?: 5 minutes after Yes as well** (it was 10): kept for more and no next creation, the model
  is unloaded and the others come back.
- **Suggestions while the helper is unloaded** for a creation come from the chat model (they failed with "is not
  loaded").
- The NAS agent stays at 2.9.16.

## What's new in 5.8.46

- **An image beside the chat model: a second try with more room.** The Tiiny lets an image model load into an NPU
  too full for it to work (flux-3-image-klein made images at 27% and 41%, and failed at 94% and 97% with "upload
  TCIM tensor failed"). When an image, an edit or a song fails beside the chat model, the app now unloads the other
  models too (the always-ready ones) and tries once more. If that fails as well, the card under the answer says so
  with the Tiiny's reason and offers Make it anyway.
- **Nothing loads by itself while Chat makes something.** The always-ready loader had put the embedding model back
  the second it was unloaded for room, and the helper tried to load in the middle of a creation. From making room
  until the creation is finished or has failed for good, the helper, the decision model and the always-ready models
  stay out; then they come back, the smallest first. Stopped, they come back at once.
- **♻ Make more with it?** After a creation for which models were unloaded, a card asks before they swap back.
  **Yes** keeps the model loaded and the others out; the next image starts at once, and the card asks again after
  it. **No** unloads it and loads the others back. No answer in 5 minutes counts as No (after Yes: 10 minutes
  without a next one); the log says which. Nothing was unloaded: no question.
- **The chat model no longer tries again by itself.** It called the tool four times in a row for a fault that wasn't
  the prompt's. It is now told plainly that nothing was made, why, and not to call the tool again in that answer.
- **The Tiiny's real reason instead of "Request failed"**, in Chat and in Create: when the plain image route gives no
  reason, the app asks once over the detailed route, which names it, and shows that.
- **The NPU level in the log** for every image, edit or song made or failed beside the chat model, with each loaded
  model's share.
- **Quality test → Writer:** a line says what a tap on ✦ New Quality set would do now, for example "Qwen4-35B-A3B
  would rewrite Summary; 4 tasks stay."
- The NAS agent stays at 2.9.16.

## What's new in 5.8.45

- **Chat keeps its model loaded when it makes something** (📌 Keep chat model, in Chat options; on to start with).
  Asked for an image, Chat took the model chosen in Create, unloaded the chat model for it, loaded it again
  afterwards and had it read the whole conversation anew, also with a smaller image model loaded and ready. Now,
  for an image, an edit or a song: a model that is loaded already is used; else one that fits beside the chat
  model (the recommended one if it fits, then the one you last chose in Create, then the smallest). Room is made
  by the helper and the decision model first and only then by the always-ready models; all come back afterwards.
  A chosen voice that is loaded stays too. When nothing fits, the app says so under the answer and offers **Make
  it anyway**, which uses Create's model and unloads the chat model for it. Switched off, Chat behaves as before.
- **Temperature test → 🎛 Apply temperature settings:** the model list marks the models with "split works" (it works
  for them on this TiinyOS and they have no Sampling values of their own); "Those the split works for"
  ticks them, and the button sets the long-task profile (thinking 0.93 · answer 0.7, for Automate, Code's Build
  and NAS jobs; chats keep the model card's values) for all ticked ones at once, with ↶ Undo. Models with values
  of their own are left alone. Before: model by model under Models → ⓘ → Sampling.
- **The tests' model lists stay open:** Clear (and the other quick choices) no longer close the list; each list has
  a ✕ at the top right, and a tap beside it closes it as before. The Decision and Temperature lists got "Clear the
  list".
- **From a log:** the "Network look" of 5.8.44 is gone again: the Tiiny's answer holds no addresses, so the second
  address can't be filled in from it (🔎 beside it stays). And a test you send yourself is no longer logged as
  sent "for tonight" when the night shift's hours are on and it starts at once.

## What's new in 5.8.44

- **The Tiiny's second address works at home with the VPN on, and sooner:** with the Tiiny on Wi-Fi only (its
  cable out) and WireGuard still on at home, the app tried the Wi-Fi address through the tunnel, which doesn't
  reach a Wi-Fi behind a router of its own: an hour "offline" beside a Tiiny that answered. Now an address in
  this Wi-Fi's own range that doesn't answer through the VPN is asked over the Wi-Fi itself, past the VPN (only
  then, only for that address, and the "Is this home?" check stays in front of it; unlocking by itself counts
  such a Wi-Fi as home or not at all, never as "through WireGuard"). And when the VPN or the network changes,
  both addresses are tried at once instead of up to two minutes later.
- **Settings → Tiiny:** the second address has its own 🔎 (it looks for an address on this Wi-Fi that isn't the
  first), and with both set, **Prefer** names the one to go back to as soon as it answers again (asked every
  5 minutes, not while something is being made); "Whichever answers" stays where it is, as before.
- **A look, nothing more yet:** once per start the log has a "Network look" line, how the Tiiny describes its own
  network (its form, home addresses and interface names; a Wi-Fi's name and hardware addresses are left out). It
  is there to find out whether the second address can be filled in by itself.
- **Bug reporter: you see and edit what is posted.** The dialog shows the issue exactly as it goes to GitHub.
  Keys, passwords and email addresses were removed before; a log line can still hold a name you chose (an
  automation, a NAS job's title, a file). Tap a line to leave it out (struck through; not posted, and not in the
  copied log either), tap again to put it back. Home-network addresses are now replaced too, in the issue and in
  the copied log: "[home address 1]", "[home address 2]", the same address the same number all through.
- **Code's preview is closed in two more ways.** Each project's page now has an address of its own in the app, so
  what one project's page keeps in the browser's storage no other project's page can read (before, all previews
  shared one). And 🌐 Open in Chrome lets the page reach only the sites you allowed for previews, not every
  encrypted address.
- **Emails: the sender's name and address.** Automations on the phone handed the model a sender's name alone when
  there was one, so a forged name looked genuine. Now it gets "Name <address>", and is told to say when the two
  don't fit. The NAS agent already hands over both; its instruction follows with its next version.
- **Automations' results are sealed with App lock on,** like Code's files: what automations ran and answered was
  readable text in the app's files. A backup carries it opened inside the backup's own encryption, as before.
- **Encrypted chats and a phone with no screen lock:** such a chat opened without any check. It now stays closed
  until the phone has a screen lock.
- **One rule before a download** (Store and Recommended models differed): bigger than the room left on the Tiiny,
  Download is greyed and says why; if it fits but leaves under 5 GB free, a red line says so and it is yours to
  start. A download that fails is tried again once by itself 5 minutes later (not when it can't fit; the log says
  what happens); if it fails again it stays failed, with Try again.
- **Videos start silent.** A result's video started with sound when its card opened or when you swiped to it, and
  several open cards played together. Now 🔇 at a video's top right switches its sound on, and only the video
  opened last plays.
- **What you have** asks for a calendar and email for automations too. Start's set-up checklist lists each only if
  you have it; the calendar line is done with the access allowed and, with a NAS, an iCal link entered, and says
  which is missing. A hidden checklist comes back from ⚙ Start settings.
- **A stopped answer and a NAS job:** when the Tiiny goes on writing after Stop while the NAS runs a job, the card
  names the job, and Interrupt asks first: it ends that job's answer too.
- **Video's time estimate is honest:** shown only for the model it was measured with; other models get no figure
  instead of a wrong one, and a saved length stays among the choices.
- **The phone's Quality test asks again after an NPU fault,** as the NAS agent's does: answers that failed just
  before the Tiiny reported a fault aren't counted against the model; they are asked once more when the NPU is up
  again. A second fault with the same model leaves its open tasks unanswered (a gap). An answer cut off at a
  task's room is now said in the log.
- **Four log lines put right:** a speed line no longer says "saves -0%" (it says saves, costs or makes no
  difference); taking a NAS job out twice isn't logged as a failure; a Quality set graded per task by the model
  best at it says so instead of naming one grader; and a job for the night says when the night shift's hours are on
  already and it starts as soon as the Tiiny is free.
- **Line icons:** six pictograms that stayed colour emoji among the line icons have one now (✅ 📚 🏠 🔘 📂 🔇); a
  check keeps it so.
- **Menus and windows on a narrow phone:** the layout test now presses every button that opens a menu or a window,
  on every page, and measures what opens. It found one: in "Shut down Tiiny Remote?" the word Cancel was cut off
  beside "Keep loaded, close"; the two now wrap.
- **What the marks mean is always shown:** under the statistics tables of the Quality, Speed, Decision and
  Temperature tests (🏆 — = ≠ ◆ ✱ ⚠ * + −) and at the foot of the tests' model lists (✓ ? ☑ 👍 ●). It stood only
  in the grey explanations, which can be switched off.
- **Smaller, from the review:** a recording stops at its 20 minutes and says so (it went on "recording" with the
  seconds standing still). Sizes and other figures are written the English way on every phone ("15.6 GB", not
  "15,6 GB"; a check keeps it so). Translate: the result's heading names the language it was translated into, a
  changed mode clears an old error, and ⇄ with a document loaded translates the result back, not the document
  again. Create → Image: a second character can't be saved under another one's name. Night queue: when the NAS
  refuses ↻, ▶, ⏩ or ✕, the page says so, not only the log. Settings → Night shift says when From and To are the
  same hour (it never opens then). Add Proton says when five accounts are the most. A job's details no longer say
  "Takes about 0 s". Automations reading the phone's calendar: cancelled events and calendars switched off in the
  phone's calendar app are left out, one you declined is marked, and the model is told when more than 80 were cut. Start's colours follow the app's own Mode, not the phone's. A model's ⓘ shows its version as
  a date. The guide's dots are easier to hit. The crash screen's two buttons have a sign.
- **Smaller:** What's new shows the three newest versions, with Show older for the rest. Windows that had a ✕ at
  the top and one at the bottom keep the bottom one (a check keeps it so). Four buttons that showed only ✕ have a
  word. Models: Installed, Store and Types wrap to a second row only where the first is cramped. The legend says
  what 💬 stands for. Settings are saved from the current settings everywhere (a check keeps it so).

## What's new in 5.8.43

- **A tool call that arrives as text is carried out** (reported from Code with Qwen4-35B-A3B): now and then the
  Tiiny passes the model's request for a tool through as part of the answer, in the model's own notation
  (`<tool_call> … <function=edit_file> …`), instead of as a call. The app acted on real calls only, so the round
  ended with that text on screen and the file unchanged. Now such text is read as the call it is, when it is
  complete and names a tool that was offered, carried out, and kept off the screen; the log says when it happened.
  In Code, in Chat (making images, web search, reading an attached file), in the Recommended models' review and in
  automations on the phone. Anything incomplete, or naming a tool that wasn't offered, is shown as it came. The NAS
  agent's automations follow with its next version.
- **Arguments that can't be read are said:** a tool call whose arguments were cut off or malformed was run with
  none, which answered with a puzzling error or did nothing. The model is now told to send the call again, and the
  log has a line.

## What's new in 5.8.42

- **The status bar goes to two lines when one can't hold it:** with 🌡 and 🌙 both showing, the NPU and CPU meters
  were left so little room that "74%" stood as three lines and the memory figures vanished. Now the state, 🌡, 🌙
  and ▾ keep the first line and the two meters get the second, across the full width; on a wide screen it stays
  one line. The widths are measured from the texts, so it follows the text size.
- **The narrow-phone check shows live figures** (it had none, so the status bar's row was never really measured)
  and now also finds a word clipped without "…". It found two: "Unload" on a loaded model's card and "Translate"
  in the bottom bar, both with big text on a narrow phone. Both mended: slimmer side padding in the cards' buttons,
  and the bottom bar's names grow with the text size only a little.

## What's new in 5.8.41

No new NAS agent: 2.9.16 stays.

- **A load the Tiiny gives up is said:** the Tiiny can accept a load, show the model as loading and then drop it
  without a word (14 Dec: one model six times, with room to spare). The app only saw the model vanish. Now the log
  and a short note say "The Tiiny stopped loading … without giving a reason". Not for what you unload yourself, nor
  while the NAS runs a job or a speed test runs.
- **Out of the door soon after coming home:** after a change of network that Android reports, the app waits 15
  seconds, not a minute, before it switches the VPN again by itself (14 Dec: 17 seconds lost to that minute).
- **"The network changed" stands under VPN** in the log, not under Unlock.

- **The keyboard stays open in Chat and Code:** at the first character the message box lost the cursor and the
  keyboard closed (reported from a Xiaomi 12T; the same on the Titan). The ✕ that appears with the first character
  was handed to the box in a way that built it anew. The box adds its own ✕ now, and automated checks type into both
  boxes and keep that pattern out of the app.
- **Count lines keep their width:** in Models (Installed and Store) and the Gallery the "3 of 114 models…" line
  shared one row with up to five buttons and was left a sliver on a narrower phone or with bigger text, broken letter
  by letter. The text keeps its width now; buttons that don't fit beside it go on the next line. A new automated
  check opens every page on a narrow phone with big text and measures each text.
- **What that check found, mended too:** Automate's Connectors chip (squeezed to a letter a line), the version line
  at the end of Settings, the start buttons of the Speed, Quality and Decision tests (their words were left 59 dp
  beside 📊 and ⓘ), and Translate's From and To (cut to "From: Det…"; on a narrow phone From now stands above To).
  The Store's Download button grows with the text size (it was cut to "Downl").

From the review of the whole app (first part: what was wrong, and what one line mends):

- **A finished result is kept when a model can't be loaded back:** a quick edit, a 3D cut-out, a continued song or
  the recommendations' review was thrown away with "Couldn't load back …" when, afterwards, a model that had made
  room didn't load again. Now the result stays, and the log and a note say which model to load yourself.
- **Share sends the file alone:** an image shared from the Gallery went out cleaned of its metadata, but with its
  prompt and details as the message beside it. Now only the file goes; ⧉ Copy under a result (and in the big view)
  copies its text: the prompt, the lyrics, what was said.
- **Excel: each value under its own column:** an empty cell isn't in the file, so the values after it slid left
  under the wrong heading and the model read wrong figures. They're placed by the cell's own reference now (with
  an automated check).
- **Translate: a long document no longer risks a crash in the background:** the text and its translation were kept
  in Android's saved state, which holds about 1 MB for the whole app. Long ones are kept in memory instead.
- **Shut down looks at the NAS:** with a job running on the NAS, "Unload and close" is greyed and says why
  (Unload and Unload all asked already); "Keep loaded, close" closes the app without breaking the job.
- **Results stay when the NAS can't be reached:** the NAS's results vanished from Automate → Results while it
  didn't answer (away, NAS off) and came back with it. The ones read before stay.
- **HTML-only emails without their style sheet:** style and script code no longer fills the start of what the
  model reads.
- **Small repairs:** news with nothing found says so to the model; a job you stopped in Create is logged as
  stopped, by its title, not as "edit failed"; a song whose session has no id shows the Tiiny's own error; the 3D
  viewer no longer trips when its file is gone.
- **✕ in the title** of every "Delete …?" and "Stop …?" question, and of Shut down, Rename chat, Forget learning,
  Forget the agent's certificate, "This pair upset the NPU before", "The NAS is running a job" and "Not enough NPU
  room". A sign on Apply, Extend, Unlock and two Delete buttons that had only the word; a long-press note on "?".
- **Texts put right:** deleting an automation said "This can't be undone" (↶ Undo brings it back); the Guide left
  the Temperature test out of Test's parts, put ⤒ bottom left (it's right), spoke of styles "A, B, C" (five, by
  name) and of temperatures read "every minute" (every 20 seconds while the NPU works); the built-in
  recommendations' reasons said "here" for the developer's measurements; the README named NAS agent 2.9.8.

## What's new in 5.8.40

No new NAS agent: 2.9.16 stays.

- **Leaving home is seen within seconds:** Android now tells the app when a Wi-Fi comes or goes (only while the app
  is open). Before, the app saw it at its next routine check: once a minute, three times slower on battery saver,
  and with another app's VPN on (a tracker protection) only after that check had failed. On 14 Dec that was nearly
  three minutes from switching the Wi-Fi off to the VPN coming on. With another app's VPN on, the Tiiny's address is
  tried for 2.5 seconds first; no connection, and WireGuard is switched on. Coming home is seen as fast. The log says
  "The network changed: …".

## What's new in 5.8.39

No new NAS agent: 2.9.16 stays.

- **WireGuard is learnt only with proof (a repair of 5.8.37):** 5.8.37 took any VPN that appeared after asking
  WireGuard on for WireGuard. With a second VPN app on the phone (a tracker protection) that one could come back on
  at that moment and be learnt instead; the app then tried in vain to switch it off at home. Now an address is
  learnt as WireGuard's only when the Tiiny answers through it while you're away from home. A VPN that is on
  without the app having asked, and isn't the known WireGuard one, is remembered as another app's and never taken
  for WireGuard. At home, a VPN that isn't told apart yet is no longer switched off by itself.

## What's new in 5.8.38

No new NAS agent: 2.9.16 stays.

- **At home on a Wi-Fi with other numbers:** where Wi-Fi and cable are two networks (a Wi-Fi router of its own
  behind the firewall), the phone's Wi-Fi doesn't hold the Tiiny's first address, and the app said "Away from your
  home network" at home, with the automatic VPN wanting WireGuard on. A Wi-Fi that holds the Tiiny's first or second
  address now counts as home. It is remembered by itself where the Tiiny answers with your key and no VPN is on;
  a foreign Wi-Fi with the same numbers is still asked about ("Is this home?").
- **"Move it" only after a move:** Settings → Tiiny offered to put a second address in another network into the
  first one's, every time. It is offered only while you change the first address to another network and the second
  still sits in the old one.

## What's new in 5.8.37

With NAS agent 2.9.16 (Settings → NAS agent → Update, or the command in nas-agent/README.md).

- **A livelier temperature:** while the Tiiny's NPU works, the NAS agent reads the temperatures every 20 seconds and
  the app fetches them as often; when it idles, once a minute as before. The 🌡 in the status bar could lag by up
  to two minutes, so a short answer passed without the number moving.
- **WireGuard with a new profile heals by itself:** asked to switch on, the app now takes a VPN that newly appears
  (and isn't one it knows as another app's) for WireGuard and learns its new address. Before, it kept waiting for
  the old address and said "WireGuard didn't switch the VPN on" although it had.

## What's new in 5.8.36

With NAS agent 2.9.15 (Settings → NAS agent → Update, or the command in nas-agent/README.md).

- **NPU faults in the Telemetry graph:** a chip "⚠ NPU faults" (shown when there is one in the time shown) puts an
  orange ⚠ on the time scale where the Tiiny's NPU reported a fault. Tap one: the values at that moment show below,
  with the time, the fault's name in brackets and the models loaded then; it stays until you touch the graph
  elsewhere. The faults go into Share summary and Share readings too. The NAS agent keeps them from 2.9.15 on;
  earlier ones show only if the phone noted them itself, without a name.
- **Answers lost to an NPU fault (Quality test on the NAS):** answers that failed in the minute before the Tiiny
  reported an NPU fault aren't the model's failures any more: they are asked once more when the NPU is up again. A
  second fault with the same model leaves its open tasks open. The phone's own Quality test doesn't do this yet.
- **Heat colours, one scale:** orange from 70 °C, red from 80 °C, in the status bar, the panel's Hottest sensor and
  the list of sensors (the bar turned red at 85, the panel had no orange). The heat alert keeps your own limit.
- **Automatic VPN:** no more tries to switch WireGuard on while another VPN is on and the Tiiny answers through it.
- **Night check:** the time of an NPU fault is in your time zone (it was an hour early).
- **Token count:** requests for images with live preview are listed as "This app (images with live preview)", not
  as a stranger named "tiinyremote".

## What's new in 5.8.35

With NAS agent 2.9.14 (Settings → NAS agent → Update, or the command in nas-agent/README.md).

- **Notes in front of every window:** ten windows (Character, ✦ Improve prompt, Extend the image, New project,
  Download a model, Recommended models, the note for Analyse, Copies kept on the Tiiny, Ready to restore, the
  password window) showed a long-press note behind themselves. They are now the app's own kind: the note shows
  inside, they follow the app's size, and each has a ✕ in its title.
- **Telemetry graph:** thinner curves; a faint grid with the time under each upright line, and the date at both ends
  from 24 hours on (both ends of 24 hours read "19:52"); a curve switched off by its chip stays as a faint line;
  hold a finger on the graph and move it, and the values at that moment show below in place of low, average, high.
- **Sampling:** a number outside its range says what it is kept as right under its box (it was said below all three,
  where the keyboard covered it).
- **WireGuard after a new profile:** the app knows WireGuard by its tunnel's address; with a new profile it called
  the new tunnel "another VPN". Settings → WireGuard VPN → Forget the learnt address (two taps), and a changed
  tunnel name forgets it by itself. The System test's VPN line says when another VPN is on.
- **System test, NAS night check (agent 2.9.14):** the Tiiny keeps its last NPU fault in its status until the NPU
  restarts again; the night check showed it as ✗ every time, also hours later, and pointed at the NAS's connectors
  and disk. Now a fault from over an hour ago is said with its time and counts as fine; a recent one is reported
  with its time, and the hint says it is the Tiiny's own report.

## What's new in 5.8.34

No new NAS agent: 2.9.13 stays.

- **Set up temperatures by Tiiny's own SSH:** the guide (Automate → Connectors → 📜 Set up temperatures) now goes by
  `tiiny ssh enable` on your computer instead of Tiiny support's log kit. Your own key stays on the computer; the
  phone and the NAS never get it. Step by step: make the key (press Enter, don't type a name; with a check and a
  fix), connect the Tiiny CLI, switch SSH on, add the NAS agent's key with one command (Share sends it to your
  computer), and "Logging in again" with your Tiiny's address filled in. Tiiny's terms for SSH apply; read them
  before you enable it. Already set up? Nothing to do: the agent's key on the Tiiny stays as it is.
- **System test:** a newer app version or TiinyOS shows as ⬆ (works, an update is out) instead of ✗, isn't counted
  as a failure and doesn't mark the log entry as a problem. The nightly test still tells you about a newer TiinyOS.
  With the app open, the nightly test's list shows at once (it showed after the next start).
- **Always ready:** a model that fails again after the 30 minutes' wait is no longer tried and logged every 30
  minutes without end: one line, then it waits until a model is unloaded, the Tiiny restarts or you load it
  yourself. Its row says "couldn't load; waiting for free room".
- **Tests:** writing a new Quality set on the phone has a Stop (tasks written whole are kept). After a phone speed
  test of several pairs, 📊 "last three tests" counts it as one test, as for a test on the NAS. The Temperature
  test's model list can be opened while a test runs on the NAS, and a NAS run starts without the phone seeing the
  Tiiny. A sampling value outside its range says what it was kept as. Telemetry says when the NAS agent hasn't
  got the switch yet.
- **Code:** ↶ Undo a round says how much room the kept rounds take, with Forget all rounds (two taps). A round that
  can't be undone is said on the page, not only in the log. A first Push to a repository the project never met
  asks once before it replaces files of the same name there. Files can't be written into a folder named .git or
  .tiiny at any depth (they were written but never listed or pushed); names like .tiinyrc are allowed.

## What's new in 5.8.33

No new NAS agent: 2.9.13 stays.

- **Has the NAS moved?** When you change the NAS agent's address to another one (a new router or firewall), the app
  lists what else still points at the old address: SearXNG, ntfy, the NAS login for unlocking, and an email account
  that runs on the NAS (a mail bridge). One tap changes the ticked ones; ports stay as they are. Only entries at
  exactly the old address are offered. Moved email accounts are tested at once.
- **🔎 Find the NAS** (Automate → Connectors → NAS agent): searches your Wi-Fi for the address that answers on the
  agent's port and fills it in. Only a connection is opened; nothing is sent, so no token leaves the phone. Test
  then shows whether it is your agent.
- **The Tiiny's second address** in another network than the first: Settings → Tiiny offers to move it into the
  new network (the same last number). Check it against the Tiiny's own before you save.

## What's new in 5.8.32 (NAS agent 2.9.13)

Update the NAS agent to **2.9.13** (Automate → Connectors → Set up NAS, step 5): it repairs 2.9.12.

- **The first model of a test is waited for.** NAS agent 2.9.12 could take a model for "dropped" while it was still
  loading ("couldn't be loaded … the Tiiny dropped it from its list"), so the first model of a Quality test had no
  answers, and a grader could fail to load the same way. 2.9.13 also looks at the Tiiny's list of models about to
  load, and only calls a load dropped after a full minute. Missing answers of a test run on 2.9.12: "Ask only these
  again" under the test.
- The test's summary counts only the models that answered.

## What's new in 5.8.31 (NAS agent 2.9.12)

Update the NAS agent to **2.9.12** with this version (Automate → Connectors → Set up NAS, step 5): kept results,
the grading room for twelve models and the helper for automations need it. Run tests you want to compare after
the update: two of the changes below change grades.

**Tests**
- **Twelve models:** the Quality test, the Speed test's main models (helpers stay at three) and the Temperature
  test take up to 12 models (9 before). Grading twelve answers side by side gets more room: 24,000 tokens, 48,000
  for long answers or a reasoning task, and never more than the grader's context window leaves, where the Tiiny
  says how large it is.
- **Tests keep what they have.** Each finished model, pair, answer and grade is kept as it comes. A stop keeps
  them ("Stopped by you: 12 answers and 4 grades are kept"), on the phone and on the NAS; a stopped or failed NAS
  test brings what it had into the app. A night job the night's end cuts off goes on the next night where it
  stopped. A model or grader that won't load costs its own part, not the whole test.
- **A stop is said once and is not a failure:** one line in the log, no "finished" notice, no fix offered for it.
- **A missing answer is not grade 1.** A model that couldn't be loaded, or whose request failed, has no grade
  for that task and is offered again; it stood in the statistics with about 1 of 10.
- **"153 minutes (2 hours and 33 minutes)" is right:** a time said again in hours and minutes was read as 33
  and got 5 of 10.
- **The grader is told when an answer is shown only in part** (its first 6,000 characters).
- **Models come back one after the other, the smallest first,** after every test and job, and for load ahead
  (GLM-OCR never loaded into a nearly full NPU and loaded in 14 s into an empty one). One that doesn't load is
  logged with what the Tiiny reports and the NPU memory, tried once more, then left until something changes.
- Decision and Temperature name a model that failed in their result. The model a stop cut off isn't kept in the
  Temperature statistics. Nightly test sends are marked only once sent. Speed keeps 400 results (100 before).
  The helper waits 1, 3 and 5 minutes for a silent NAS (3, 5, 8), and stops waiting when the NAS job is gone.

**Safety**
- **"Is this home?"** A Wi-Fi with your home's addresses that isn't the network remembered as home (a hotel, a
  café) is asked about once. Until you answer, nothing is sent to the Tiiny's address there and the VPN is left as
  it is; before, the app switched WireGuard off there and sent the Tiiny's key to whatever had its address. A "No"
  can be taken back in Settings → WireGuard VPN. A fresh setup is unchanged.
- **A repository copied from GitHub** records how it stood there from its own files. It was read from the project
  open before, so a later Push could overwrite newer changes on GitHub. For projects copied since 5.8.22: Pull once.
- GitHub names: a branch with ".." is refused; a pasted link to a branch or an issue finds the repository.
- **Incognito:** a long attachment's text stays in memory. Shared copies of a chat are cleared after 10 minutes.

**Code**
- **↶ Undo a round** takes two taps and can itself be undone: the project as it was before is kept as a round.
- Closing a file with unsaved edits asks first. A failed save is said. A file written in parts is checked after
  a round that broke off, too.

**The app**
- **Long-press notes in the app's own bubble:** any length, wrapped, long enough to read; a tap closes it.
  Android's own note cut them to two lines. A button with two notes says one.
- **✕ in every input window,** two taps: the first turns it red, the second clears.
- **📈 Telemetry:** one graph over the whole time asked for (°C left, % right), a chip per curve, Share readings
  (a table) and Share summary; no Close at the foot. It asks every minute again after a miss (it rested an hour),
  counts the models loaded, and records the NPU's watts from the day the Tiiny's status gives them.
- **🌙 stays in the status bar** while the NAS agent is set up ("🌙 0" with an empty queue): tap for the queue.
- A topic's news comes from your phone's region (always the US edition before); with fewer than three items the
  world's is added. No location is read.
- A locked Tiiny at its second address is found. The NAS agent's own log comes every ten minutes.

**NAS agent 2.9.12**
- Everything under Tests above for tests on the NAS. In automations, long web pages are condensed by your helper
  when the speed test found it worth it beside the main model and it is loaded (emails and the calendar never pass
  through a second model). Calendars: a moved meeting of a series shows once. No "Night shift" notice when nothing
  finished. Smaller repairs: the address change-over, the key on a redirect, a reason with every failed request.

## What's new in 5.8.30 (NAS agent 2.9.11)

Update the NAS agent to **2.9.11** with this version (Automate → Connectors → Set up NAS, step 5): telemetry and the
Tiiny's second address need it.

**Tiiny**
- **📈 Telemetry (Activity):** the Tiiny's hottest sensor, NPU and CPU load and memory over the last hour, 24 hours or
  7 days, each with its lowest, average and highest. The NAS agent (2.9.11) reads them once a minute: one short
  read-only status request, and the temperatures it reads anyway. It keeps 7 days on the NAS and rests for an hour
  after three misses in a row. "Record on the NAS" in the same window switches it off. Power isn't in it yet.
- **A second address:** a Tiiny on Wi-Fi and on a network cable has two addresses. Settings → Tiiny takes both; when
  the first doesn't answer and the second does, with the same API key, the app uses the second and exchanges the two
  in the settings. The NAS agent (2.9.11) does the same for its own work.

**Tests**
- **Speed statistics: last three tests.** The latest tests one by one (when, pair, speeds, where), as in Quality and
  Decision; the same list is in Share. It replaces 5.8.29's "Last test" column.
- **Decision statistics** say for each of the last tests whether it was asked as now or as until 5.8.27 (5 of 18
  beside 18 of 18 was the old way of asking beside the new).
- **System test: ■ Stop.** Ends it at once with the checks done; the rest is one line, "stopped by you".
- **The day's lists** leave the Store out when the app wrote it to the log that day already.
- **A test "for tonight" the NAS didn't confirm** isn't queued a second time (as for tests run now since 5.8.29).
- **A NAS job you stop or take out** is said so in the log.

**Behind the scenes**
- **A layout test** in the checks before each release: on a first start, with the gesture bar, with the three-button
  bar and on a square screen, the Welcome tour's Next button is tapped where the app says it is and must move the
  tour on (the fault of 5.8.14 to 5.8.28 on phones with the three-button bar).

**Chat and helper**
- **The ⤒ button** sits bottom right, above the button down: bottom left it covered the start of the last line.
- **Helper:** one load at a time. In 5.8.29 the two ways it loads by itself could start in the same second, and the
  log said "would need another model unloaded" about a helper that was loading fine.

## What's new in 5.8.29 (NAS agent 2.9.10)

Update the NAS agent to **2.9.10** with this version (Automate → Connectors → Set up NAS, step 5): 2.9.9 left
connections open, which made the app's requests time out.

**NAS agent**
- **"Timeout" from the NAS agent (since agent 2.9.9):** the agent answered and then left the encrypted connection
  open, often for minutes. The app took it for one it could use again, sent its next request into it and waited 15
  seconds for an answer that never came, most of all when removing a job right after reading its result. The agent
  now closes the connection with its answer, and the app asks for a fresh one each time, which also ends the timeouts
  with an agent still on 2.9.9. Besides: 128 connections may wait at once instead of 5, the agent writes down an
  answer that takes more than 5 seconds and a connection it turns away, and the app's log says after how many seconds
  a request failed.
- **One sync at a time:** the app could start the same sync ten times at once (the agent's log came in ten times). A
  job that is brought in but couldn't be removed on the NAS is removed quietly later, not reported as "Couldn't bring
  in … brought in already".
- **A test the NAS didn't confirm:** when the NAS doesn't answer the sending of a test, the app asks whether it
  arrived and follows it there. Before, the phone ran the test too, beside the NAS's own run, and each unloaded the
  other's models. If the NAS can't say either, the test isn't run on the phone as well, and the app says so. A result
  that is in but couldn't be removed on the NAS no longer shows as a failed test.
- **Automations without a chosen model** take only a loaded chat model, by the Tiiny's own list of types (one took
  Parakeet, a speech model, and failed with "does not support chat").

**Tests**
- **Speed test:** a test that falls back from the NAS to the phone loads its pair itself (every run failed with "is
  not loaded"); so does "Again" for pairs that didn't finish. 📊 Statistics show when each pair was last tested, and
  sort by Newest: a new test of a pair only moves its averages, which looked as if the test were missing.
- **System test:** the first test of a day (by hand or at night) writes the models installed and the Store to the
  log, so a shared log always has current lists. Two email accounts at one provider each get their line ("Email
  gmail.com (1)", "(2)"): the second one took the first one's place, and one account was missing.

**Chat and helper**
- **Helper:** the chat says "Helper: loading …" while it loads by itself, and it is looked at the moment a model has
  loaded, not up to a minute later. While the NAS runs a test it waits; a NAS that doesn't answer is asked again after
  3, 5 and 8 minutes and then taken as off (before: the helper only loaded after the first answer, without a word).
- **Long FLAC and Ogg files** are no longer refused: the first minutes the phone can pass on go to the Tiiny, with a
  note under the file and in front of the transcript saying how much it covers.

**Everywhere**
- **The tour** keeps its card above the system's bars: on phones with the three-button bar (OnePlus, Android 16) the
  card lay under it and Next couldn't be tapped.

## What's new in 5.8.28 (NAS agent 2.9.9)

Update the NAS agent to **2.9.9** with this version (Automate → Connectors → Set up NAS, step 5): the decision and the
temperature test on the NAS need it.

**Tests**
- **Decision test, asked the right way:** a chat model now gets the question quoted, to rate and not to answer
  ("Rate this message; do not answer it"), in the test, on the NAS and in Thinking on Auto itself. Until now bigger
  models answered the question instead. A reply with no rating counts as "answered instead of rating" (its own column);
  results from until 5.8.27 stand apart in the statistics, as they don't compare. New: ■ Stop (also for a test followed
  on the NAS), and ⓘ with the 18 questions, the depth each should get and how the ranking works.
- **Temperature test:** Models ▾ picks up to 9 models, each loaded in turn; it runs on the NAS or 🌙 Tonight too. 📊
  Statistics keeps the results per model and TiinyOS version, with Share and Clear history; after a TiinyOS update a
  result is marked "to test again". ⓘ says what the test does and asks.
- **Quality test:** Tasks ▾ offers the Quick check as a third choice (no grader; the button says "Quick check: N
  models"). The grader is asked with the fixed seed too. The statistics mark an answer that is word for word the same
  as last time (=) or another one (≠). A request that failed in a task the app checks is "not answered", not a 1, and
  is offered again under the test. A grader that used up its room is asked again with more room and a penalty against
  repeating, not just the same again for longer. A model or grader that won't load costs its own part, not the whole test.
- **Out of date, said at each test:** Speed, Quality, Decision and Temperature show ⚠ at their top when a model or
  TiinyOS was updated since the results, whatever the Test automations do.
- **Test automations:** two more switches, Decision and Temperature. The automatic Quick check goes into the night
  when the night shift is on (it ran in the day, beside what you were doing).
- **System test:** ⓘ lists every line and what it checks; after it unlocked the Tiiny itself it no longer says "locked"; the NAS's night-check line is
  always there. The nightly one isn't run without a way home (it listed 13 ✗ for one cause): it says "not run: no
  connection" once and tries again until noon.

**Waiting instead of colliding**
- **The waiting line:** Send in Chat, Code and Translate while a test, a job on the NAS, Create or another answer
  has the Tiiny puts the message in a line above the box ("⏳ Waiting for: …"). It goes out by itself when that's
  done; ⏩ Send now sends it anyway; ✕ takes it back. While a chat's own answer is being written: ⏳ Send after.
- **Phone and NAS:** a test started on the phone waits for a job the NAS is running ("Start now" starts it anyway);
  Unload asks first while the NAS runs a job; a test on the NAS pauses between two of its models for an automation
  that's due, and an automation that still has to give up says behind which job.
- **🌙 count:** read again right after an automatic test is queued, when the status panel opens, every two minutes
  whatever the live link says, and at once when the agent has restarted (it stood still for half an hour).
- **Load, then send:** the message is no longer dropped while the "unload to make room?" question is open.

**Chat, Code and models**
- **Thinking loops:** a loop is now thinking that truly repeats, back to back (or its last lines six times). Quoting
  the same code a few times while moving on no longer breaks the thinking off, in Code and Chat.
- **Sampling:** your own values stay in their own slot per model while Model card or Long tasks is set; ↺ at the left
  of each box sets it back to the long-task value (0.93 / 0.7 / 0.5); the explanation says what the temperatures, the
  penalty and "Only for long tasks" do.
- **Headlines without a topic:** from the top stories of your phone's language and country (Google News' own
  edition; with Only SearXNG, its news of the day in your language), not a search for the words "top news". Lists
  ("Top 10 …") and news sites' front pages are left out; Google News links are shortened to the article's own
  address where the link carries it. On the NAS too.
- **Search stays in sight:** in Activity the search field stays open while it holds text; Activity, Models, the Store
  and the Gallery say "search: …" in their count line, with ✕.
- **Recommendations, a new built-in set (10 Dec 2026)** and what the review is told about your tests:
  - second image pick FLUX 3 Image Klein (Artificial Analysis'
    open-weights board: 1038, beside Qwen-Image-2.1 at 1046) instead of HiDream-O1-Image-Dev (807 there; the high
    figure belonged to HiDream-O1-Image, which the Store doesn't have); the helper has one pick, Qwen3.5-9B-Turbo
    (your tests: its helper job takes 11 s, Qwen3-4B's 18 s). It replaces a reviewed set once.
  - grades from an earlier Quality set are named as that ("earlier,
    easier: not comparable") instead of standing beside the current set's as "harder Quality set" (a model tested only
    on an old set showed 10.0).

**Fixed (from the full read of the code)**
- A Pull from GitHub could delete files held back as secret. Dictation could end the app when the microphone was
  taken. A result with a not-a-number in it could empty a kept list. Speed's ■ Stop vanished during the repeated-start check.
- Undo of a round, and Restore, copy first and swap after: a failure half-way leaves what was there. A key that can't
  be decrypted is never overwritten with an empty one. A damaged chat, project list or Gallery list keeps a ".bad"
  copy before anything is saved over it. A camera photo survives the screen being rebuilt. A model loaded meanwhile
  isn't deleted from under its work. Models that made room come back when the load fails.
- A streamed piece that is the word "null" stays in the answer; Tavily with no hits goes on to the next engine; pages
  wrapped in one form (or with their headline in a header) are read; Translate takes shared text while a document is
  attached, and says when a long text was only partly translated; ■ Stop during a tool call isn't an error; the "Read
  this site?" question shows on every page; all-day events over several days appear on each day; FLAC/Ogg over 5
  minutes is refused with a reason instead of cut silently; the helper loads by itself again with the NAS off; test
  selections survive opening Test before the model list is there; "tonight's queue" lines survive an unreachable NAS;
  an NPU fault with the same words is reported again; Read text (OCR page) reads Office files as Chat does; 🌙 Tonight
  can't queue twice; one failed round no longer discards a recommendation review; an automation Android restarts
  doesn't run and notify twice; App lock "At once" no longer locks the app under its own prompt; the quiet status bar
  shows 🛡 and 🌙; "Ask about a document" opens the file chooser.

**Security**
- **Unlocking by itself needs more than the address range:** through WireGuard, with the NAS agent's proof, or on a
  network the app remembers as home (learnt where the Tiiny answered with your key while the app was open, or where
  you unlocked by hand). On a new router the first unlock is by hand. The mark tells apart networks that share a
  range by chance; it isn't proof against someone copying your network on purpose (the NAS agent's certificate is).
- **App lock:** switching it off asks the phone's unlock.
- **Bug reporter:** issues are public, so only the log's issues are copied, without search entries or model names in
  the state line.
- **A site's OK is per chat** (✓ This chat, until the app closes) unless you choose ∞ Always.
- Code's preview rule is on every project file, not only .html; five more plain-http connections check for a private
  address; German wording that tries to instruct the model is recognised; a tool answer cut for length keeps its
  closing mark; "Continue in chat" warns when a result holds text that looks like instructions to a model.
- **NAS agent 2.9.9:** slow-header connections are cut off after 30 seconds; its files are readable by its own user
  only; a password inside an address never reaches its log.

## What's new in 5.8.27
- **Sampling per model (Models → ⓘ → Sampling):** the temperature while a model thinks and the one for its answer.
  Model card (as before: Qwen's own values for Qwen models, nothing for the others), **Long tasks** (thinking 0.93,
  answer 0.7) or your own values, with "Only for long tasks" (Automate, Code's Build, jobs on the NAS). The penalty
  for the one try after a thinking loop is yours to set too (it was fixed at 1.5; the long-task profile uses 0.5).
  Automations now send a temperature at all (they sent none). The NAS agent 2.9.8 uses the same values.
- **Temperature test (Test):** whether your Tiiny can split thinking and answer into two requests with their own
  temperatures, and what that costs in seconds, after a short and a long conversation.
- **A new Reference for the Quality test:** thirteen tasks, nine of them with one right answer that the app checks
  itself (arithmetic with times, reasoning, reading code, a tool call, the newer of two facts in a long text, staying
  on task when the text says otherwise, saying what isn't there, data extraction, following instructions), and four a
  grader grades (summary, translation, code, a German letter). The first Reference had become too easy, leaned on the
  grader for five of its eight grades and tested nothing long tasks need. Its results stay in the statistics, under
  "until 5.8.26"; every model owes the new one once (Test automations do it by themselves). The Quick check is the
  nine checked tasks; a new Quality set gets six harder checked tasks from the app (three before).
- **Code, files from the phone:** ⋮ → ＋ Add files copies files into the project (a name already there gets -2, nothing
  is overwritten); ⋮ → ⇓ Project from a .zip makes a new project from a .zip, the opposite of Share as .zip (up to
  2,000 files, 20 MB each; one folder around everything goes).
- **Models on narrow screens:** a model's name keeps its line; its buttons move below it when there's no room beside
  (they had squeezed the name to one letter a line).
- **Automate, news without a topic:** a process now reads the top stories, as its field says, on the phone and on the NAS.
- **Quality answers repeat:** every answer is asked with a fixed seed (the Tiiny passes it to the model), so the
  same model gives the same answer next month and grades compare; Qwen models are asked at their model card's
  temperature (0.3 while thinking was near what Qwen warns makes them repeat).
- **Speed test, the helper job:** the summary must keep at least 3 of 5 facts of the chat it condenses; a helper that
  is quick but drops them no longer counts as the quicker helper.
- **Decision test:** 18 questions (12 before), six of them not giving themselves away by length or tone; ranked by
  share, so earlier results stand beside new ones. On Auto, a short follow-up ("And why?") is rated together with
  the message before it.
- **NAS agent 2.9.8:** an agent automation on the NAS asking for news without a topic gets the top news (an empty
  search went to SearXNG and failed). Update the agent: Automate → Connectors → Set up NAS, step 5.
- An agent automation's news results are labelled as news, with their topic, for the model.

## What's new in 5.8.26
From a Slytherin run over the app's text, buttons and code:
- **One sign per word:** Cancel is ✕ everywhere, Undo ↶, Save ✓, Edit ✎; Load, Try again, Gallery and Translate each
  show one sign (some pages had another).
- **Fewer grey lines:** those that only repeated "?" or the long-press notes are gone (Activity, Automate and Create
  results, Start, Settings).
- **Fixes:** a refusal by the Tiiny while uploading (speech, a document) is shown with its reason, no longer as "lost
  the connection"; a camera photo left behind when Android ended the app is deleted at the next start; a damaged saved
  image size no longer stops Create → Image from opening; the nightly Gaps marks a gap as tried only once the NAS has
  taken the job (a refusal leaves it open), and one whose grader is gone no longer holds up the other kinds.
- **Hold any button:** every button and chip in the app now says what it does while you hold it, without doing it
  (5.8.25 began with Automate and Activity). Chips that only pick a value of their row (a size, a tag) need none.
- **Headlines with "Only SearXNG":** asking for today's news without a topic failed with no reason (the model then
  fell back to an ordinary search). SearXNG is now asked for the top news.
- **A failed chat tool is in the log:** when news, a search or another tool of the chat fails, Activity says so (only
  the model heard of it before).
- **Copy and Share under an answer** offer the same two: Answer, Question and answer ("Copy both" is gone from Share).
- **Beta releases:** if GitHub drops the APK while publishing (5.8.25 came without one for some hours), the build now
  notices and uploads it again.
- **Late Sunset and Pine Forest have their own title faces** (with Typefaces on "Designed pair"): Fraunces, soft and
  warm, for Late Sunset; Lora, with brush-like curves, for Pine Forest. They shared Ink & Paper's and Alpine Slate's.
- **Greyed controls all say why:** some twenty buttons and switches that were greyed without a reason now give it
  on a tap.
- **⚠ Issues, without false alarms:** the "WebSocket look" (a description the system test writes) no longer counts
  as an issue; a routine check that couldn't connect says, as a timed-out one does, that it's routine.
- **Under the bonnet:** Chat and Code share the one-image retry, the "no room" check and the thinking line; the gap
  jobs are built in one place for "All gaps" and the nightly pick; a lost connection is reported in one place.

## What's new in 5.8.25
- **Switches on the right:** every switch now stands after its text, on the right, across the app (some were on the
  left: Privacy and backup, Unlocking, WireGuard VPN, Display, Automate's editor, Create's options).
- **Styles without letters, A to Z, and two new ones:** Alpine Slate, Graphite & Brass, Ink & Paper, **Late Sunset**
  (warm dusk greys with terracotta and rose, serif titles), **Pine Forest** (forest greens with moss, rounded titles),
  Wallpaper; each light or dark.
- **Every button says what it does:** hold a button for a short note, without it doing anything; done page by page,
  first Automate (with Connectors) and Activity, the chips and tools included (on Automate the grey line about agents
  and processes gave way to the notes on Agent and Process).
- **Code → GitHub, conflicts after ⇓ Pull:** 👁 Compare shows both versions line by line before you choose (red −:
  only here, green +: only on GitHub). With several files in conflict, tick some or ☑ All, then Keep mine or Take
  GitHub's for all of them at once.
- **Log, calmer:** when Android doesn't let the app show its background notice (the app was started in the
  background), the log says so plainly and no longer as a problem; nothing was lost then either. The model list is
  written again only when the models themselves change, not at nearly every start.

## What's new in 5.8.24
- **Choosing a source, the same everywhere:** 📷 Camera, Gallery (what you made) and 🖼 Photos (the phone's), A to Z,
  on Describe, Edit, Read text, 3D, Video's first frame and Translate; Describe and Edit had no Gallery, and Create's
  tools had no camera. "From your images" (your newest images) is on every image screen but Translate. Read text has
  📄 File too, instead of one "Choose an image or document".
- **Short names in ＋:** Camera, Files, Gallery, Photos in Chat and Code; Gallery has its own sign.
- **Audio:** 📄 File, Gallery, 🎙 Record (they were "Pick a file" or "Upload…", "From your audio" and Record).
- **The file chooser opens where you were:** each chat, Code project and Create tool keeps the folder of its last
  file; anything new starts on the phone's main storage (it opened in the last folder used anywhere). A phone's
  chooser may ignore the suggestion.
- **Translate a document:** Text has 📄 File (PDF with a text layer, Word, Excel, PowerPoint, text). A long text is
  translated in parts of about 6,000 characters until it's all done; before, everything after the first 16,000
  characters was left out without a word.
- **Settings → Display → Explanations:** on to start with; off hides the grey lines that explain a screen, for
  when you know the app. "?" still explains everything; warnings, states, counts and long-press notes stay. A chat's
  warnings (no SearXNG address, a model not made for tools) now show in red.
- **Transcribe (ASR) and Read text (OCR):** the names everywhere (Models' types and lines, Always ready, messages,
  Start); in Create the task buttons are just ASR and OCR, to save room.
- **Shorter names:** menus and buttons say just what they are (Settings: Pictograms only, Quiet / Standard, Shown 👍,
  Mode Auto (Phone), Auto / Square / Tall, Emoji / Lines, Wallpaper after the designed styles, SearXNG, else phone;
  Save and test, Add Proton, Make a token, Download missing, Built-in set, Edit, New chat, Don't warn again…); what
  they leave out is in "?". An answer's Share menu: Answer, Copy both, Question and answer. Code → GitHub's long
  paragraph moved into "?".
- **Settings' "?" in the order of Settings:** a step per section, A to Z, each saying where it is; Web search has
  its own step now.
- **Create stays at the top:** opening a tool with an earlier result no longer scrolls down to it; a result that
  finishes while you watch still does.
- **Long press explains while you hold:** a sign-only button's note comes once it's been held about half a second,
  as Android's own tooltips do (it came only when the finger was lifted). Lifting it afterwards still doesn't tap.

## What's new in 5.8.23 (NAS agent 2.9.7)
- **A locked Tiiny is said as one thing:** after a restart the Tiiny answers 502 until it's unlocked. The System test
  and the night checks now say "locked after a restart" once, instead of 7 ✗ for TiinyOS, Token count, Model Store, the
  NAS agent and the NAS's Tiiny and NPU checks; the notice reads "Tiiny locked after a restart". The NAS agent no
  longer asks the NPU while the Tiiny is locked.
- Update the NAS agent to **2.9.13** (Automate → Connectors → Set up NAS, step 5).

## What's new in 5.8.22
- **The answer's row, A to Z:** ↻ Again with more room (after a cut-off, an answer with no room left, one the Tiiny
  stopped sending, or ⏩ Answer now), 🔁 Another model, ⧉ Copy, Share, Translate. **✎ Edit** your newest question
  and ask again (↶ Undo puts it back). In Code too.
- **⤒ steps up:** to the start of the message you're in (a long thinking, a long answer), then message by message to
  the top; a streaming answer no longer pulls you down meanwhile.
- **⏩ Answer now** sits in the 💭 line, with its word; the thinking timer keeps counting when you scroll away, and
  🌡 shows when the Tiiny is above your heat limit.
- **■ Stop:** nothing written says so in the bubble (no empty grey one); if the Tiiny goes on writing the stopped
  answer, a note says so, and after a minute ■ Interrupt on the Tiiny ends it there. The log notes each stop.
- **Stay connected, also when Android ends the app:** the checks start with the app (not its screen), Android is
  asked to start the notice again, and its own scheduler wakes the app every 15 minutes for a check and the widgets.
- **Code:** ⇓ Pull from GitHub (changes since the last copy, push or pull; a copy kept first; files changed on both
  sides are yours to choose), and Push asks you to pull first when GitHub is newer. Big files are written in parts
  (append_file), no backup copies, and a broken tool call from the Tiiny ("Failed to parse tool call arguments") is
  answered instead of ending the work. Screenshots are blocked only while a file that looks secret is open; the
  GitHub token field works like the API key in Settings.
- **Long files and pages, faster:** reading on goes without thinking (the round after the end thinks as set),
  straight to the part asked about, with "📄 Reading part 4 of 12"; long web pages come in parts too.
- **🌐 Sites allowed** in Settings → Privacy and backup, each with ⊘ Revoke; each question and refusal is logged.
- **Unlocking by itself proves it's home:** with the NAS agent set up, its pinned certificate must answer first (a
  hotel Wi-Fi with the same address range can't, nor another VPN), and the password goes only where home is proved or
  through WireGuard. One rule for the background unlock, the nightly test and Stay connected; unlocking by hand is
  your call. The nightly test doesn't unlock when unlocking by itself is off.
- **A broken connection mid-answer** says so, with ↻ Ask again under it, and the log notes whether the app was on
  screen and which network the phone was on.
- **The pictogram legend in topics, A to Z** (Activity and log, Automate, Chat, Code, Create and Gallery, Everyday
  buttons, Model types, Models, Pages, Settings and privacy, Status bar and the Tiiny, Tests, Welcome tour and Start).
- **Several images at once:** up to 3 from the phone's picker, or long-press in the Gallery to choose several.
- **Every sign-only button explains itself on a long press** (also with Labels on "Pictograms only"), and the long press
  doesn't trigger it; CI checks every button. The pictogram legend has one sign per row, with line pictograms for
  ↶ ⤒ ↻ ⏩.
- **Narrow phones:** Activity's count gets its own line and its buttons wrap (A to Z); more button rows wrap instead
  of running off the screen, and a screen test checks a 320 dp phone with large text.
- **Always ready stops retrying a load that never finishes:** after 2 in a row (a model shown loading, then gone)
  it says so and waits 30 minutes, or until a model is unloaded.
- **Settings keep what you type:** every section with fields (Tiiny, WireGuard VPN, Web search) has its own ✓ Save
  once something changed (only "Unlocking after a restart" had one), and choosing an Always ready model no longer
  drops a password half typed.
- **Backups, safer:** the backup's date and phone come from inside it (the NAS's list could be changed), restoring
  carries on when you leave Settings, the remembered password is used without being shown (👁 Show asks the lock),
  a new password other than the remembered one is typed twice (12 characters or more), and a weekly backup that
  can't read its password on a new phone says so.
- **Long files, whole:** the safety check reads a long attachment to its end, and a long PDF added to a project
  keeps all its text. Reading on in your own file still works when the model may only search the web.
- **Chats:** the wide layout has Share; 🌐 a page's question shows its whole address and which chat asks, and
  "Waiting for your OK" shows meanwhile; ■ Stop is heard while d3 rates a question and while a site question waits.
- **One sign per action:** ↶ Undo everywhere (↩ is Back), ↺ Restart and Restore; Delete and Cancel in confirmations
  carry 🗑 and ✕; menus A to Z (Labels, Status bar, Recommended models, Typefaces).
- **NAS agent 2.9.6:** its night check starts nothing new after 75 seconds and isn't run twice when the phone's
  nightly test asked; the night shift's push says how many jobs were done, not what they were; load ahead tries again after a busy
  minute; wrong tokens from many addresses at once get no answer. The System test shows a temperature reading that
  stopped (a missing key) as a problem; Test sends the settings first; a backup the NAS refused says why.
- **Smaller things:** Always ready loads back to back after an unlock and pauses after Unload all (until you load a
  model, or 10 minutes); web pages' encryption lines are tagged Search; GitHub's expected 404 for a new branch isn't
  a problem any more; Create asks a song model about itself only once it's loaded; the chat searches less often.

## What's new in 5.8.21
- **Night check, also with the phone in flight mode:** the NAS agent (2.9.5) checks its side at 03:40 (the Tiiny,
  the NPU, temperatures, email logins, calendars, SearXNG's age, its disk) and pushes via ntfy when something fails.
  The phone runs its System test from 3:00, in the background too, or in the morning once it's online again; the
  NAS's result is part of it, and one notification opens 🔬 Analyse.
- **Backups that travel:** encrypted chats, and Code files sealed while the app lock is on, go into a backup opened
  (inside its own encryption) and are sealed again with the new phone's key, so they open there. 📅 A weekly backup
  by itself: at night, while charging, on the home Wi-Fi, with the password remembered on the phone. A new backup
  password needs 12 characters or more (with a strength hint).
- **Stay connected with the app closed:** the connection's checks and unlocking go on after the screen is closed or
  swiped away, as long as Android keeps the app running; every 15 minutes on battery saver, every 5 after 10
  minutes without reaching the Tiiny.
- **⏩ Answer now** (Chat, Code, a chat job on the NAS): the thinking stops and the model answers from what it has
  thought. **↻ Again with more room** after a cut-off answer, **⤒** back to the start of a long answer, and the
  💭 line shows how long and how much it has thought.
- **↶ Undo:** every Code Build round (the last 10 per project), changed or deleted automations, removed project
  files. Code refuses a rewrite that would make a big file much shorter (unless asked), and 📚 marks big files.
- **Reading on:** a long chat attachment, a long web page and one whole email (NAS agent) come to the model in parts.
- **Helpers first, Create first:** d3 is loaded before an answer on Auto when it's kept ready; a Create model makes
  room by unloading the helper and d3 first (they come back by themselves).
- **Safer:** screenshots are blocked only while a key or password shows, in an open encrypted chat and in Code;
  copied keys are marked sensitive and cleared after 60 s; with the app lock on, 👁 Show asks for it and Code
  projects are sealed like encrypted chats. Code's preview and the chat's open_page load a new site only after you
  allow it (once per site). A link whose words aren't its address shows where it goes. An http:// ntfy address
  outside your home is marked. More keys are cleaned from the log, and CI checks it.
- **NAS agent 2.9.5:** a fixed image version in the setup file (updates are a choice), no answers after 10 wrong
  tokens from one address for 15 minutes, a push after an unclean restart or when the Tiiny seems to have restarted,
  an empty automation list from a new phone doesn't wipe the NAS's, results older than 90 days go, the loaded
  models are shared between its watchers.
- **Faster:** long chats draw only what's on screen; answers are drawn paragraph by paragraph; settings are read
  from memory; Gallery previews are kept; project search keeps its pieces; the Store and the WebSocket look wait
  until after the start; the model list is shared for 2 s.
- **Clearer:** a set-up checklist on Start; a state line on top of 🔬 Analyse, Share log, the 🐞 bug reporter and a
  copied System test; the newest System test goes with every analysis; each ✗ opens its fix; Copy as text for the
  System, speed, quality and decision tests; "helper off" is a button; empty pages say what to do; offline says why;
  loading shows how far and how long; a long press on a sign-only button says what it does; History's search opens
  a chat at its match; chats are named by their source (a result, a shared file); TiinyOS updates and an old SearXNG
  are marked in the System test; what repeats in the log is written once.
- **🔬 Analyse thinks at Very high:** on Auto, d3 once picked Medium for a log: 8k of room, all of it used for
  thinking, and no answer came. Log analysis now thinks at Very high unless you choose another level yourself.
- **🔬 Analyse reads up to 80,000 characters** of the log (40,000 before), and its chat is named "Log 9 Dec 15:30"
  instead of by the helper, which sees only the prompt and once named one "No log file was attached". Other chats'
  names now know what's attached too.
- **Helper first, then the answer:** when the helper would load by itself beside your chat model (Load automatically
  when useful), sending loads it first and the answer starts after it, instead of the helper loading while the model
  writes (which waited up to 5 minutes and then loaded anyway). That answer can already use it.
- **Calmer log:** the encryption line of each server is written once (again only when it changes), not at every app
  start, and the NPU status's 502 while the Tiiny restarts is written once, not every 5 seconds.
- **Code reads long files to the end:** read_file showed at most 60,000 characters, so the end of a bigger file (a
  100 KB page, say) could never be read, and models patched it blind by adding overrides at the end. Long files now
  come in parts of whole lines, each saying where to read on, and Build is told to change code where it is.
- **NAS setup guide:** a new agent gets the tighter Docker settings from the start, and step 7 adds them to an agent
  set up earlier (one command, shown without the token).

## What's new in 5.8.20
- **Android 16 as the target:** the app now targets Android 16 (SDK 36). Its changes were checked: the app already
  draws edge to edge, goes back with the system's back gesture (with the preview animation), and fixes no orientation.
- **Smaller and faster (R8):** unused code and resources are left out of the app and the rest is optimised. Class names
  stay as they are, so the log and bug reports read the same. All processor types (ABIs) are still in.
- **Checked on Android 16:** CI installs the release build on an Android 16 emulator and opens every page.
- **Safer on other networks:** the Tiiny is unlocked by itself only at home or through WireGuard. On another Wi-Fi a
  device at the Tiiny's address could have asked for the login key and the password; every plain connection now
  goes only to private addresses.
- **Web pages, search results, emails and calendars are marked as data** for the model (as attached files were), and
  once an answer has read the web, it can only search and read on: a page can't make it create, speak or load.
- **Your message stays in its chat:** switching chats while Auto picks the thinking level sent it to the other chat;
  attachments and a waiting message now stay with the chat they were meant for. An encrypted chat that was answering
  when the app locked closes when the answer is done.
- **Smoother:** opening a chat, sharing a project, restoring a backup, the live image preview and the 🌙 buttons no
  longer work on the screen's thread; long answers are drawn at most every 50 ms; the Store list is worked out only
  when something changes.
- **Turning a tablet** keeps what you typed in Settings and Connectors, the full view and the 3D viewer, the search
  and the tour's step.
- **Sturdier:** an Office file that unpacks to gigabytes, or a huge GitHub repository (now up to 60 MB), no longer
  stops the app; a damaged automations file is kept aside and said; automations follow a new time zone after a
  flight; a page with thousands of open tags is read in a moment.
- **Every button with its sign and word** (Create's start buttons, the tests, the tour, Forget, Download, Undo…); the
  pictogram legend lists every sign; the Store's sorts are A to Z; a crash note is shared without keys.
- **NAS agent 2.9.4:**
  - a hostile web page or email can no longer keep the agent busy for hours, and emails are fetched up to 256 KB each;
  - a full disk no longer locks every job out, a backup needs room plus 1 GB, and a damaged file is moved aside;
  - at most 64 connections at once, so a device on the network can't use up the NAS;
  - an automation at 02:30 runs on the night the clocks go forward;
  - repeating calendar events: every second week, a set number of times, several weekdays, and cancelled dates;
  - a review opens only pages its searches found; a calendar link can't redirect into your home network;
  - an ntfy token stays out of the log; a night job no longer has the Tiiny asked all day before the night;
  - at most 16 connections from one device, and a connection must speak within 10 s;
  - docker-compose.yml: the agent runs with no special rights (cap_drop, no-new-privileges, a process limit).

## What's new in 5.8.19
- **Widget (Chat, Dictate, Translate):** a line below the buttons: a green dot (the Tiiny answers) or a red one (it
  doesn't), how many models are loaded and how full the NPU is, with the time the app last saw it. A tap opens Models.
- **🔬 Analyse reads more of the log:** the Store listing becomes one line and only the newest model list and
  WebSocket look stay, so the 40,000 characters a model reads cover hours more. It no longer remarks on missing notes. A log
  that is still too long is cut between entries, not mid-line, and the model is told that this is on purpose.
- **Widget (Tiiny status):** the dot is green or red, then the NPU, then the chat model; no more "Tiiny" in the line.
- **Quieter log:** Create's question about a song model ("is it loaded, what can it do") is logged once per model when it
  fails, not each time you pick the model.

## What's new in 5.8.18 (NAS agent 2.9.3)
- **NAS agent in parts:** the same agent, now in eleven files by topic (storage, sources, model, jobs, tests, make,
  research, decision, load ahead, link, interface) instead of one of 4,200 lines. Nothing changes in what it does;
  updating is optional.
- **Current libraries:** Android build tools 8.13, Kotlin 2.2, built against Android 16 (SDK 36) with the AndroidX
  libraries that go with it (Compose, lifecycle, WorkManager, biometric unlock and more). The app still targets Android 15.
- **Screen tests:** CI now opens Chat as a phone would and checks the order of its options, chips and Attach menu.
- **Fixed:** the camera's file address is made only when you take a photo, not each time Chat, Code or Translate is
  drawn.

## What's new in 5.8.17
- **Attach (＋ in Chat and Code) A to Z:** File, Image from the Gallery, Image from the phone, Take a photo.
- **Chat options in groups:** the on/off switches first, A to Z (Can make things, Encrypt, Helper, Suggestions, Web
  search), then Mode and Thinking, then the actions, A to Z (New chat, Search, Share ▸, Summarise). The same order on
  wide screens.

## What's new in 5.8.16
- **A to Z:** Settings sections sort their settings by name (a setting that belongs to another stays under it; buttons
  last), and so do Chat options (now just Encrypt, Search, Share ▸, Summarise, with a sign each), Test automations,
  Translate's kinds and the NPU memory list in the status panel.
- **📊 Model statistics:** speed with the average before the last runs; quality one line per set (Quick check,
  Reference, each Quality set) as in Quality statistics, with places among the installed models; "1 answer".
- **🐞 Bug reporter** (the new name) sits at the top of Activity, beside ⚠ NPU faults.
- **Pictograms:** the statistics window, the Bug reporter, What you have and the statistics tables show line
  pictograms again (they used Android's plain text); every build now checks that no screen does that.
- **A quieter log:** the NAS's backup list and results are read without a log line (a failure shows once, when it
  starts; the backup list says it in Settings); the model
  list, the Store and the NPU's first reading are logged at a start only when they changed.
- **Smaller things:** the heat alert's slider without dots, 60 °C and 95 °C at its ends; "Check for updates" keeps a
  word with pictograms only; Choose photo and Pick a file have their signs; the automation editor's switch always
  reads "At a set time"; "1 request" in Tiiny stats; no stray space after the status in shared logs.

## What's new in 5.8.15
- **📊 A model's statistics** (Models, beside ✎ Rename): your chats with it, its speed tests (the last ones in a row),
  its newest quality grade and place, the decision test, NPU faults with the hottest temperature then, and the hours
  it was used in the last 28 days.
- **🐞 Bug reporter** (Activity): a title and what happened, then a GitHub issue opens in your
  browser, filled in with your text, the app and Android version and the log's issues (shown before; cleaned like the
  log). You sign in with your own GitHub account and tap Submit; the whole cleaned log is copied to paste below.
  GitHub issues are public; it goes only to GitHub.
- **Beta** (Settings → App updates): each new version as soon as it's built; everyone else gets it a day later, as
  the release marked Latest. The same app, updated the same way.
- **🧰 What you have** (asked once after the welcome tour; Settings, at the top): a NAS, a WireGuard VPN. What you
  don't have is left out (the VPN and night shift sections, the NAS agent in Connectors) unless set up already.
  Someone who used the app before keeps everything shown.

## What's new in 5.8.14 (NAS agent 2.9.2)
- **The log stays after a restart:** the newest 500 entries (already without keys, passwords and email addresses) are
  kept encrypted on the phone and come back after a restart or a crash, with a line where the new start begins. A
  crash is written to the log first. Off in Settings → Privacy and backup deletes them.
- **🔬 Analyse beside errors** (with the next-step buttons) and **after a failed System test**: the 15 minutes before
  (the System test's own time; in Chat, only on the newest answer) go to a new chat in Log analysis.
- **✍ Note** (Activity, long-press entries): what you know about them is saved as a file of the project Log analysis;
  Analyse takes it into account.
- **🌡 Heat alert:** a notification when the Tiiny's hottest sensor goes above 75 °C (Settings → In the background:
  on/off and a slider, 60–95 °C). Once per crossing, again after 5 °C cooler, at most every 30 minutes; while the app
  is away with Stay connected on, read every 5 minutes. Create warns in red before a job on a hot Tiiny.
- **🩺 System test each night** (off to start with): between 3 and 5 while the app runs; a notification only when
  something fails, and tapping it opens 🔬 Analyse.
- **🪙 Tokens per automation** (Automate → Results): today and in the last 7 days, per automation, the biggest first;
  each result shows its tokens. Phone runs from now on; NAS runs from agent 2.9.2.
- **Share this chat** (Chat options): the whole chat as text or as a PDF.
- **✕ clears** (tap twice) in Chat's and Code's message boxes, Translate, Automate's task, Make an image's negative
  prompt, a character's description and the loop prompt.
- Update the NAS agent to **2.9.2** for tokens of NAS automations (Automate → Connectors → Set up NAS, step 5).

## What's new in 5.8.13
- **🔬 Analyse** (Activity, left of Share): what's shown, or the entries you chose, goes to a new chat in the project
  Log analysis with a prompt: what went wrong and why, what's normal, what to do next. A new chat each time, so an
  old log can't mislead; a very long log loses its oldest part.
- **⚠ Issues** instead of ⚠ Problems only: the filter chips fit on two lines.
- **Start:** the original order is now asking first, then making things, then the tests (Original order under the tiles brings it back).

## What's new in 5.8.12 (NAS agent 2.9.1)
- **Results after a restart:** after the NAS agent starts again (e.g. after 🔑 New key), the first result or job
  change shows at once; a job starting shows at once too. Away from home the app asks the NAS less and less often
  (up to every 2 minutes, 5 on battery saver), and a refused token no longer fills the log.
- **🔑 New key, safer:** none while a job or automation runs on the agent; if its answer can't reach the app, the
  agent drops the new key and keeps the old one; when the answer is lost the error says how to get the token back.
  Changing `AGENT_TOKEN` in docker-compose.yml replaces the token from New key again. The agent's own reason shows
  (e.g. "try again in 5 minutes"), and the address being edited is saved first.
- **Clearer reasons:** the automation editor's Save says what is missing (name, task, time, day, tool, NAS agent).
- **Wording and pictograms:** "can't be reached" throughout (also from the agent), "image" in Video's default prompt;
  🔑 ☑ 🔋 👆 ↗ drawn as line pictograms with a legend; Clear and Create/Save with their signs.
- Update the NAS agent to **2.9.1** (Automate → Connectors → Set up NAS, step 5); docker-compose.yml now has
  `init: true` (optional).

## What's new in 5.8.11
- **Lighter code:** chat storage (saving, the index, encrypted chats, History search) has its own file, and every
  build now checks that no code is left unused. Nothing changes in use; chats stay where they are.
- **Dates follow the phone's language** after a language change, without restarting the app.

## What's new in 5.8.10 (NAS agent 2.9.0)
- **🔑 New key for the agent** (Automate → Connectors → NAS agent): a new token and certificate in one step, e.g.
  after a phone was lost; the app keeps the new token and pins the new certificate once the agent shows it.
- **The agent tells the app:** while the app is open, a finished result or a job change shows at once (no waiting
  for the next round). The agent names what it can do, so a button that needs a newer agent says so when tapped.
- **Fewer checks when they can't matter:** on battery saver the Tiiny is checked 3 times less often, with the screen
  off every 5 minutes (a locked Tiiny still every minute), and after 2 minutes without reaching it every 30 s.
- Update the NAS agent to **2.9.0** (Automate → Connectors → Set up NAS, step 5).

## What's new in 5.8.9
- **Greyed out? Tap it:** a greyed-out button, chip or switch says why in a short note, with the fix where there is
  one (no model loaded, the Tiiny can't be reached, a test running, the NAS agent needed…). Across the app, the same
  way 🌙 Tonight already did.
- **Buttons:** the last ones without a pictogram have one (💭 Show thinking, ✓ Save, ☑ All, 🗑 Delete today / all,
  ⏻ Close); Cancel is ✕ Cancel everywhere.
- **One word list** (WORDS.md in the code): e.g. the Tiiny "can't be reached" in sentences, "not reached" in short
  lines; Delete is for good, Remove only takes off a list.

## What's new in 5.8.8
- **Widgets:** pictograms only, no words under them (their names stay for screen readers).
- **The Tiiny VPN tile is gone:** WireGuard's own tile does it.
- **Code → GitHub:** a greyed-out Push says why (no token, no repository, or Code still busy).

## What's new in 5.8.7
- **Code → GitHub:** a branch that isn't there yet is made from the main branch; after pushing to it, **⇄ Pull
  request** opens on github.com to see the changes and merge them (the token needs Pull requests: read and write).
- **Share to the app:** in another app, Share → Tiiny Remote: text or a link, up to 3 images, or a document, to
  Chat (attached, ready to ask about) or, for text, Translate.
- **⏳ Queued:** a message sent while the Tiiny can't be reached waits and goes once it answers again (while Chat
  is open).
- **Tiiny status widget:** whether the Tiiny answers, the chat model and the NPU, as the app last saw them, and
  Chat. The quick widget and the two tiles stay as they were.

## What's new in 5.8.6
- **Legend complete:** the remaining marks have entries too: ▴ ▾ (a panel open or closed), ▼ ▲ (a table's
  sort), ◂ (back in a menu), ▸ (more inside a menu), ◩ (transparent background) and ▫ (a model of a kind without
  its own sign).

## What's new in 5.8.5
- **System test kept:** the last check (only that one) stays, with its date, also after a restart, until the next
  replaces it. TiinyOS shows its own version now (not a package's).
- **⊘ Forget learning** (Start settings, below Learn from use): clears what was learnt, after asking.
- **Pictograms:** ◎ 🔁 ↺ 🙈 🩺 🛡 ✗ have line icons now; 🔓 🔍 📝, ✓ ✗ —, ● ○, ★ ☆, ☑ ☐ and ▸ ▾ have
  legend entries, ⊘ includes Forget learning.
- **Log:** the tests (system, quality, speed, gaps, by themselves, decision) are their own kind, **Test**, no longer
  Chat or Device.
  A connection error's text is no longer cut off.

## What's new in 5.8.4
- **🔍 Search** where lists get long: this chat (↑ ↓ through the matches) and History (titles and messages;
  encrypted chats only while open), Code (the conversation, the project's files, and Find a project from 6 projects),
  Automate (automations and results) and Activity (the log; Share sends what's shown).
- **Automate:** automations sort newest first, A–Z, by type, last run or next run; results also by type, and From:
  one automation's results.
- **Settings in your order:** they start A–Z now; long-press a section's title and drag it elsewhere; ↺ A–Z
  sorts them again.
- **🔁 Another model:** under an answer, the same question (with the chat up to it) to a model you pick, loaded
  first if needed; its answer comes at the end of the chat, named with the question. The chat keeps its own model.
- **Next steps after an error:** an error offers the likely fix as a button (System test, Settings, Models,
  Activity).
- **What's new:** after an update, only what changed since your last version, each with a button to it.

## What's new in 5.8.3 (NAS agent 2.8.1)
- **Encrypted chats:** Chat options → 🔒 Encrypt this chat keeps a chat's file encrypted (AES-256-GCM, a key that
  never leaves the phone), so a backup or a copy of the app's files can't be read elsewhere. In the app it opens
  after an unlock; History shows "🔒 Encrypted chat", and its answers don't show in notifications. ⚠ If the phone's
  key is lost (some resets, a backup restored onto another phone), it can't be read any more. Older backups and what
  the Tiiny keeps of a chat (🗃) aren't encrypted.
- **Hide in recent apps** is now its own switch (Settings → Privacy and backup), on if App lock was. On Android 12
  and older it also blocks screenshots.
- **Plain http only to private addresses:** the Tiiny, SearXNG and ntfy (app and NAS agent) are reached over plain
  http only at private addresses (your home network, the VPN); anything else needs https, so the API key never
  crosses the internet unencrypted. Names are looked up (kept 30 s). Pages the chat reads from the web stay as they are.
- Update the NAS agent to **2.8.1** (Automate → Connectors → Set up NAS, step 5).

## What's new in 5.8.2
- **Lighter image chats:** an image goes to the model at full size; once you send the next message, older images
  shrink to 1024 px, except those marked ◎ Full size (under an image before sending, or in the chat until it shrinks).
  A chat from before says so at the top. Tap an image in a chat to attach it again.
- **Faster start and History:** titles, models and projects are kept in a small index, so the app no longer reads
  every chat (images and all) when it starts.
- **No metadata in images:** results used in Chat, Create or Code, and images shared from the Gallery, go out
  without metadata (a generator's prompt or workflow, camera details, location); images from the phone were already
  saved anew without it.
- **One-image models:** Models → ⓘ shows when a model learnt to take 1 image, with 🖼 Allow 3 images again; a TiinyOS
  update allows 3 again by itself.

## What's new in 5.8.1
- **Up to 3 images a message** in Chat and Code, for every model that sees images (👁), each with its ✕. A model
  the Tiiny refuses more for gets the message again with the first image (said in the chat and the log) and takes
  one from then on: its picker stops at 1.

## What's new in 5.8.0 (NAS agent 2.8.0)
- **Gaps all at once** (Test → Test automations, below Gaps): ⟳ Check for gaps counts every open gap afresh (the
  model list read again first), by kind, with about how long; ▶ All gaps now and 🌙 All gaps tonight send them all in
  blocks (8 Reference models or speed pairs, 4 Quality, renewed or more-room models, one kept test), asked first.
  The Gaps text names the "more room" kind too.
- **No loading by itself during tests:** the helper's automatic loading now also waits while the NAS runs a test
  (it loaded beside Arete in a gap test); its notes are in the Models log.
- **Start:** ⚙ at the right of the title. Learn from use no longer switches itself off after a tap (opening a page
  counted as the end of a drag), and a tile counts only after 3 taps within 12 hours.
- **Installed and Store alike:** the same spacing and card layout, the Store's abilities as the same pictos, "On your
  Tiiny" (orange) or "Not on your Tiiny" where Installed says "Not loaded", Reload beside Share.
- **Writer of the next Quality set:** everyone at 1st and 2nd place (ties by the grade shown), 3rd place only when
  1st and 2nd are one model each and it's at most 0.3 behind; tied models share their number. Model menus (Writer,
  tests, helper, decision model) keep each name on one line, as wide as needed.
- **Undo always on top:** with a list open (Chat's history, say), "deleted · Undo" shows inside it.
- **Pictograms checked:** forgetting a certificate now uses ⊘ (with revoking the calendar), not the padlock that also
  means "seed kept"; 🔀 in the decision test and the new screens draw as line pictograms; the gear is a cog, and
  "Keep it loaded: Settings → Always ready" always says where it goes.
- **From the log:** chat models in the decision test get 16 tokens for their word (5 cut some off: "without an
  answer"), and the agent logs the first unclear answer of a model; the NAS's report line names the best model; the
  system test names the version the device reports and keeps "API key" readable in the log; the live channels' look
  tries the way TiinyOS 0.1.61 takes the key first (no more 403 notes).
- **Shorter texts** in the decision test, system test and fast helper.
- **Reviewed (app and agent), fixed before release:** the helper's automatic loading asks the NAS before it shows
  anything and then waits 5 minutes (no log line or NAS question every few seconds during a test); "All gaps" marks a
  gap only once its job was taken (a refusal, such as a full queue, leaves it open and says how many went), doesn't
  send renewed tasks twice, reads the refreshed model list and asks an older agent to update for "more room"; Undo
  sits at the top of an open list, so a long list can't hide it, and also shows in the certificate and calendar
  dialogs; the system test reads the version key more strictly.

## Tiiny Remote 5.6 at a glance
- **Recommendations planned around the NPU:** the careful chat models fit beside everything kept loaded, the helper
  and the decision model included.
- **Downloads wait their turn:** at most 3 at a time, the rest in a line that survives a restart.
- **Thinking without loops:** Qwen's own sampling settings, loops caught, and Code with Chat's thinking depth.
- **A review that researches:** benchmarks per task, comparisons, its own lookups mid-round, the NPU budget.
- Update the NAS agent to **2.7.2** (Automate → Connectors → Set up NAS, step 5).

## Tiiny Remote 5.5 at a glance
- **Up to 5 email accounts** for automations, each folding to one line with its address once tested, and a
  "Set up IMAP" guide in plain words (app passwords for Gmail, GMX, Bluewin, iCloud, Yahoo; why Outlook.com can't).
- **New work starts with the right model:** after a review of the recommended models, the next new chat, code
  session or creation picks the 👍 model for demanding work, not the one kept loaded in the background.
- **Cleaner model menus:** Qwen-Image's prompt enhancers are no chat models any more; 👍 models first, then A–Z.
- **Guides work offline:** "Set up temperatures" shows its steps without the NAS agent.
- **Web research that finds numbers:** model cards' benchmark rows, the original's card for a fine-tune, benchmark
  sites only, and "nothing found" said plainly; abliterated/uncensored models aren't recommended.
- Update the NAS agent to **2.6.5** (Automate → Connectors → Set up NAS, step 5).

## What's new in 5.7.21 (NAS agent 2.7.9)
- **Decision test (Test → Decision test):** chat and classification models (like d3) answer the same 12 questions on
  how deeply to think, one after another, on the phone or the NAS (🌙 Tonight too); ranked with those at most 9% of the
  NPU first (a decision model stays loaded beside the chat model), then right answers, time and size; 📊 Statistics.
  The **decision model** is chosen here, as the helper is in Speed test (Automatic: a d3 model by its name), with a
  link to Settings → Always ready; "Easy questions to the helper" moved here. Its requests now carry the app's name, so
  the Tiiny's token count lists them under "This app".
- **System test (Test → System test):** one tap runs every manual test read-only: the Tiiny (key, TiinyOS, unlocked;
  unlocked only if locked), unlocking after a restart (the NAS login shows "not used" while direct unlock works), the
  token count, the Store, the live channels, each email account and calendar, the NAS agent (version, night shift,
  temperatures), web search, SearXNG, app updates and the VPN; ✗ with why and → what to do; the list goes to the log.
- **Test page:** its parts alphabetical (Decision, Quality, Speed, System test, Test automations, formerly "By
  themselves on the NAS"); Start has a tile for each test, opening its part.
- **Quality tests:**
  - Thinking out of room (no answer, or one cut off): first twice the room (◆), then without thinking (✱); Gaps asks
    tasks answered without thinking again with twice the room. Grading that thinks to its cap gets 32k once more, and
    long answers get it from the start (not only the reasoning task).
  - Writer of the next Quality set: Automatic (task by task) or one of the top 3, for the whole set or only for ties.
  - Statistics: Installed on Tiiny (also for Speed and Decision) shows only the models on the Tiiny now; Quality
    shows the last three tests.
- **Fast helper:** "Load automatically when useful" loads it beside a chat model it's at least 25% faster than, if it
  fits (nothing is unloaded for it). In Code, on Auto without a decision model, the helper picks the thinking depth.
- **Voice heard while it's spoken** (TiinyOS 0.1.61, a built-in voice): through the Tiiny's live speech channel, with
  Stop ending its speaking too; otherwise the whole file as before (the log says why).
- **Models:** Installed and Store look alike: search, free space, the same filter chips, Sort (the Store also by
  Newest) and Share.
- **Start:** ⚙ beside the title: the order (yours, A–Z by tile or by type), Learn from use, and colours by type, on
  Start and elsewhere (bottom bar, Create's kinds, page titles).
- **Automate:** Connectors at the right of the top row.
- **Code preview:** at most 8 requests at a time (the others wait, up to 15 s), and exactly the announced length sent.
- **Reviewed (app and agent), fixed before release:** the system test says ✗ for a TiinyOS that doesn't answer (not
  "older"), skips Unlock when the Tiiny can't be reached, and stops waiting once an unlock has stopped; the helper is
  loaded by itself only when the Tiiny says it fits (never a swap offer nobody asked for), once per set of chat models;
  streamed speech hears Stop within a second, falls back when the audio ends without an end, and plays a WAV piece at
  its own rate; the live channels aren't opened for an https address (the key would go unencrypted); dragging a Start
  tile with learning on turns learning off; Automate's colour is grey (Chat's blue stays apart); the Store's Newest
  sorts by date as numbers. Agent: odd numbers in a job (infinity, not-a-number) no longer fail it, the decision
  test's ties and "easy" match the app, a model that couldn't load shows as not answered, and Stop is heard between
  the retries of an answer or a grading.

## What's new in 5.7.20 (NAS agent 2.7.8)
- **On the NAS too, the helper and d3 stay loaded:** when a NAS job needs room, the agent now picks what to unload as
  the app does (the smallest model that frees enough, else the biggest first), and the app's helper (while on) and the
  d3 decision model (Thinking on Auto) only if nothing else frees enough. The app tells the agent which ones they are.
- **Extended review (app and agent), fixed:**
  - Live channels: a refused channel no longer retries every second; a channel closed when the app leaves the screen
    or a quiet models channel no longer switches itself off for an hour; leftover connections can't overwrite a new
    one; frames that break the protocol close the connection; model checks after a change at most every 2 s; the key
    never reaches the log (also when the Tiiny echoes it), and a pasted key with a line break isn't sent.
  - Making room always leaves 1% to spare, also in the swap offer.
  - Crash screen: Android's record of a crash isn't shown again after the app's own note, nor for a crash in normal
    use; its text says "keys and passwords are removed".
  - The code preview in Chrome refuses addresses with control characters and can't be framed by other pages.
  - Agent 2.7.8: the temperatures' kept-open connection lasts at most an hour (a key taken off the Tiiny stops the
    readings within the hour), isn't tried while the key isn't allowed yet, and is closed when it hangs; making room
    waits until unloaded models are gone before choosing again; SearXNG: one strike per search, a changed address
    starts fresh, and "SearXNG answers again" is logged; a quiet news day isn't taken for blocked engines.
  - Cross-check: a Tiiny that never answers a live channel's handshake switches it off instead of a silent retry;
    the swap offer no longer counts the 1% twice; model checks don't hold up the live channels; camelCase keys
    (accessToken) also stay out of the log; the agent's wait for unloads survives a network blip.
  - Old leftovers removed: the quality test no longer sends the models to set aside (2.7.5 tests from a clean slate).

## What's new in 5.7.19
- **The helper and the d3 decision model stay loaded:** when a model needs room (Chat, Code, Create, loading one
  yourself), the helper (while it's on) and d3 (with Thinking on Auto kept loaded) are unloaded only if nothing else
  frees enough; the other models make room first.

## What's new in 5.7.18
- **Speech channel, looked at again:** it greets with its audio format only while a voice model runs (during a NAS
  test everything is unloaded). Until it has, the app looks again every 10 minutes while it's open, sends nothing, and
  logs the greeting once.

## What's new in 5.7.17
- **Live NPU status works:** the Tiiny takes the key as the WebSocket subprotocol (a Bearer header is refused); the
  look found it and the live feed uses it.
- **Live models:** the Tiiny's running-models channel sends the loaded and loading models on every change, so a load
  or unload shows at once, and the app checks the model list every minute instead of every 15 s while it's open.
- **The speech and model-check channels' greetings in the log, with their values** (formats, supported calls; ids
  left out): they describe the channels themselves, to decide on speech that starts sooner.

## What's new in 5.7.16
- **Live channels, second look:** the Tiiny refused all four with HTTP 403 (the key, not a missing route; the log
  wrongly guessed an older TiinyOS). The look now tries each channel at its documented and its inner address, with the
  key as Bearer, as the WebSocket subprotocol the Tiiny's documentation also names, both, and none, and logs which one
  works (or what the Tiiny says when it refuses). The NPU status's working way is kept for the live feed.

## What's new in 5.7.15
- **A look at the Tiiny's other live channels:** once per app version, the app connects to the Tiiny's WebSockets for
  running models, speech and the model check, sends them nothing, and logs only the form of what they send by
  themselves (keys and kinds, never a value). It's for building on them next: models shown loaded the moment they are,
  and speech that starts sooner.

## What's new in 5.7.14 (NAS agent 2.7.6)
- **Live NPU status (TiinyOS 0.1.61):** while the app is open it follows the Tiiny's NPU status as it changes (a
  WebSocket) instead of asking every 5 seconds, and a new NPU fault shows the moment the Tiiny reports it. On an older
  TiinyOS, or if its messages aren't what the app expects, the log says so once and the app asks every 5 s as before.
- **One SSH connection for the temperatures (agent 2.7.6):** the agent keeps one connection to the Tiiny open and reads
  the sensors over it each minute, instead of logging in every minute (787 logins in 13 hours in the Tiiny's journal).
  It still runs only the one command the key is allowed; after a Tiiny restart it opens the connection again.

## What's new in 5.7.13 (NAS agent 2.7.5)
- **Quality tests on the NAS from a clean slate:** as the speed test and the phone's quality test, only the model
  answering (or grading) is loaded; the helper, the decision, embedding, OCR and voice models are unloaded meanwhile
  and come back afterwards (before, only the helper and d3 were, and small models stayed beside the tested one).

## What's new in 5.7.12 (NAS agent 2.7.4)
- **More room to grade Reasoning:** grading the Reasoning task may think up to 32,000 tokens (twice the room of the
  others, at least 16,000), on the phone and on the NAS (agent 2.7.4): with nine answers it thought past 16,000 and
  wrote no grade.

## What's new in 5.7.11
- **Code: attach images and files, as in Chat:** ＋ beside the message adds an image (for a model that sees images)
  or up to 5 files (PDF, Office, text), read on the phone and sent with that message.
- **Code: 🌐 Open in Chrome:** the preview's page opens in Chrome with everything a browser offers (camera, microphone,
  picking files). It's served only to this phone (127.0.0.1, under a secret path, read-only, never the app's own
  .tiiny or .git files) and may load only its own files and encrypted (https) addresses, so it can't read from the
  Tiiny or the NAS; the app's notification keeps it running while Chrome is in front, and it stops 30 minutes after
  the last use. Inside the app's preview, picking files now works too.

## What's new in 5.7.10
- **Queued shows at once:** after "Ask only these again", 🌙 Tonight or a test sent to the NAS, the NAS queue is read
  again right away, so "Asked again: in the NAS queue" replaces the buttons at once (before, only at the next sync, so
  it looked as if nothing happened). A second tap while it's being sent does nothing.

## What's new in 5.7.9 (NAS agent 2.7.3)
- **Two recommendation reviews on the NAS both count:** what a review asked was kept in one file, so a second review
  queued before the first came back was lost ("the app no longer knows what it asked"). Each review now keeps its own.
- **Blocked search engines, less noise (agent 2.7.3):** when SearXNG's engines refuse (CAPTCHA, "too many requests")
  three times in a row, the agent searches DuckDuckGo directly for 15 minutes, and logs it once instead of on every
  search.

## What's new in 5.7.8
- **Statistics, centred:** results sit centred in Speed statistics and in each Quality set's table; model names (Main,
  Helper, Model, Graded by) stay at the left, and "Every test" stays as it is.
- **Examples say which:** with buttons set to signs only, each ＋ under "Start from an example" has the example's name
  beside it (Morning news, Research agent…); NPU faults shows its count beside ⚠ too.

## What's new in 5.7.7
- **Statistics, tidier:** model names (Model, Main, Helper, Graded by) show at most 25 characters (sorting still uses
  the whole name); a heading on two lines is centred, and "t/s" is never split across lines.

## What's new in 5.7.6
- **Statistics show everything whole:** in Speed and Quality statistics each column is as wide as its widest
  entry, so model names, "Graded by" and every number show in full (the table scrolls sideways).

## What's new in 5.7.5
- **SSH algorithm names readable in the log:** names like sntrup761x25519-sha512@openssh.com looked like email
  addresses and were hidden as ***@***; real addresses still are.

## What's new in 5.7.4
- **Set-up guides say what they set up:** with buttons set to signs only, each 📜 now has its target beside it
  (IMAP, Proton, iCal, NAS, ntfy, Temperatures, SearXNG), so the guides are told apart at a glance.

## What's new in 5.7.3
- **The app opens again (fixes the stop at start since 5.7.0):** one of the log's privacy filters, new in 5.7.0, had a
  pattern that Android's own regex engine refuses (a bare "}"), while the computer-side tests accept it. The log
  couldn't load, so the app stopped as it started, and the crash screen, which uses the same log, stopped too.
  The pattern is fixed, the crash screen no longer depends on the log, and CI now checks every pattern with
  Android's engine (ICU).

## What's new in 5.7.2
- **When the app stops as it starts, now really shown:** the moment of the crash is noted by the same clock as the
  start (a file's time can be rounded to the second, so 5.7.1 missed a crash in the first second), and what Android
  itself recorded about the app's end is shown too (also a crash in native code).

## What's new in 5.7.1
- **When the app stops as it starts:** the next start shows why (with Share and Try to start again) instead of
  stopping again; the reason is written down from the very first moment of the start. A test in CI now starts the app
  and opens every page.

## What's new in 5.7.0
Update the NAS agent to **2.7.2**.
- **Connectors:** ⊘ Revoke beside "Allowed ✓" in Calendar (Android takes the access back when the app is next closed;
  before Android 13 the app's settings open). Set-up guides with 📜, "Set up IMAP" beside "Set up Proton". Forgetting
  the Proton Bridge's certificate asks first. Email Test: accounts one after another, sign-in and inbox only, one more
  try after a slow answer; typing elsewhere is kept while a test runs; Test can't be started twice.
- **Start:** "Write down a recording" (Transcribe) and "Make a music loop" (Loop).
- **Tests:** a NAS result is brought in once (two syncs at once doubled it), dated when it ran; renewed Quality tasks
  tracked per model, closed only once graded, answers to an old version left out; old prompt-enhancer results left
  out; draft gain 1.0× explained ("no draft model").
- **Security:** the agent link never falls back to plain HTTP; SSH answers only password prompts and logs the NAS key's
  fingerprint; a home network's public IPv6 counts as home; the Code preview opens only tapped public links; the shared
  log hides more kinds of secrets; nothing goes to Android's cloud backup or phone transfer; a restore leaves no plain
  passwords on disk.
- **Fixes:** Photo and Speech translation reach the translating step; Stop ends an answer at once; "busy" sent with
  HTTP 200 is noticed; an update isn't started twice after a timeout; big audio files no longer close the app; backups
  run on after leaving Settings; Undo only brings back what's still there; Back keeps its way after a rotation or the
  app lock and closes the side menu first; the app lock prompt can't get stuck; automation notices each keep their own
  place, ask for permission, and Run now keeps running in the background; summer-time changes keep scheduled times;
  all-day events in the right day; a rendering video survives being away from home; the microphone is freed when busy.
- **NAS agent 2.7.2:** stopped or deleted jobs never run, the final state is always written, a job interrupted by
  three restarts fails instead of looping, /status answers without waiting, holds per app, models the phone uses aren't
  unloaded, keys don't follow redirects to other hosts, unknown email charsets, the example token is refused, the
  quantum-safe check is honest on older OpenSSL, the image is Debian trixie (OpenSSL 3.5).
- **More fixes:** a chat answer is shown in batches (a long thought no longer slows the screen), loops are caught in
  answers that think inside <think>, an automation being edited asks before discarding changes, Code's "Clear this
  conversation" asks first, the Gallery image picker reads only what's on screen, SSH keeps asking for the kind of key
  the NAS showed before.
- **NAS agent 2.7.2 also:** night jobs pause when the night ends and go on the next night (morning automations get the
  Tiiny), its setup is read from disk only when it changed.
- **Texts:** every action button has a pictogram and a word; the legend lists them all; About lists what the app talks
  to and its libraries; "status bar", "Medium", "Transcribe", "Try again", "image" and British spelling throughout;
  menu paths match the screens; lists of equal options are alphabetical; long tour steps are split.
- **Code:** the largest files are split into smaller ones by topic (no behaviour changed), and CI also runs Android's
  lint and checks the packaging.

## What's new in 5.6.17 (5.6.15 and 5.6.16 weren't built)
- **Quantum-safe key exchange:** the app's encrypted links (the NAS agent, email, the web) now offer X25519MLKEM768
  (ML-KEM-768 together with X25519: safe as long as either holds) through Conscrypt 2.9, which the app brings along,
  since Android's own TLS doesn't offer it yet. SSH to the NAS (Unlock) asks for the post-quantum key exchanges
  first. A server that doesn't know them gets the classical exchange, as before. Certificates are checked as
  before.
- **Test (NAS agent) lists each link and its key exchange:** the phone's link to the agent, and the agent's to
  ntfy, SearXNG, your email accounts, the web and the Tiiny's SSH; the same lines in the log.
- **Email:** an account's certificate must now name its server (JavaMail didn't check that by itself); Proton
  Bridge keeps its pinned certificate.
- **NAS agent 2.7.1:** tests its links' key exchange (GET /tls) and logs its OpenSSL version at start.

## What's new in 5.6.14
- **Texts:** the Gaps switch (Quality test) and its Guide step name renewed Quality-set tasks; the Preview Guide step
  and the Code model's instructions say a preview page can load from the web but not send to it.

## What's new in 5.6.13
- **A renewed task is a gap, not a new set:** when ✦ New Quality set renews tasks of a set that has results, the set
  keeps its id and every other grade. The renewed tasks' old grades leave each result (the average counts the other
  tasks meanwhile), and Gaps asks every model only the new tasks tonight, each graded by its writer; then each model's
  result is whole again.
- **Pages from the web can't be turned towards your home network (DNS rebinding):** the app and the NAS agent fetch a
  page from exactly the address they checked. https: the connection's address is checked before anything is sent;
  plain http: fetched by hand from the checked address; the Code preview loads web files through the app (only GET:
  a preview page that sends data to the web doesn't work there).
- **NAS agent 2.7.0:** each job's input in its own file and the progress line in memory: the job list is no longer
  rewritten every few seconds while a model writes (with pictures queued, tens of MB each time).

## What's new in 5.6.12
- **A job stuck at "running" after the NAS agent restarted (fixed in agent 2.6.9):** a job that was running when the
  agent restarted (an update, say) stayed "running" for ever: nothing ran it, ✕ couldn't stop it, and Always ready
  kept waiting for that "test" (5 Dec: Arete's quality test at task 3 of 8 for hours, d3-lite and the helper not
  loaded back). Now such a job is queued again when the agent starts, and ✕ stops a left-over one at once.
- **Night queue: ▶ Run now** beside ✕ starts a waiting night job at once (agent 2.6.9).
- **Always ready: ▶ Load** beside a slot whose model isn't loaded loads it with one tap.

## What's new in 5.6.11
- **Set up Proton, step by step as it worked:** a clean start (old container and data removed), the maintained image,
  login and info at the Bridge's prompt, the Bridge started for good, a check that it runs, then here; what each Test
  failure means.
- **NAS agent 2.6.8:** at least 4 seconds between two SearXNG searches (a review's dozen lookups in seconds made the
  search engines behind SearXNG answer with CAPTCHAs and "too many requests").

## What's new in 5.6.10
- **Set up Proton:** uses dancwilliams/protonmail-bridge, a maintained fork of the shenxn image. The shenxn image
  breaks once the Bridge updates itself ("libfido2.so.1: cannot open shared object file"); the guide says how to switch,
  keeping the login.

## What's new in 5.6.9
- **Statistics:** tap a column's heading to sort by it (numbers best first, text A–Z; again: the other way round, ▼/▲).
  Long headings take two lines, so the columns are narrower.
- **Quality sets written by the best at each task:** the first Quality set is written whole by the best model; after
  that, ✦ New Quality set renews it task by task. A task is written anew by the model best at it, which then grades
  it for all others; its own answer is graded by the second best at that task. A task whose writer is still the best
  (or tied) stays. Needs NAS agent **2.6.7** for tests on the NAS (older agents grade every task by one model).
- **Proton Mail:** through Proton's Bridge in Docker on your NAS (needs a paid Proton plan). "Set up Proton" (Automate
  → Connectors → Email) shows the two commands; ＋ Add Proton fills in the NAS's address, port 1143 and STARTTLS with
  "Own certificate": the Bridge's certificate is pinned the first time, on the phone and on the NAS agent (2.6.7), and
  must stay the same after; Forget certificate after setting the Bridge up anew.
- **Built-in recommendations of 5 Dec:** chat DaisyRose-27B-Turbo (Qwen3.8 with reinforcement learning on agent tasks;
  the best here in both quality sets, 9.6 and 8.8; 56%, fits beside the kept models at 99%), then Qwen3.8-27B (52%,
  the most room); fast chat Ornith-1.5-35B-A3B-Turbo, then Qwen3.6-35B-A3B-Turbo. NPU shares from the new Store list.
- **NAS agent 2.6.7:** reviews and chat jobs on Qwen models get Qwen's temperature and top_p, as the app does; a speed
  test whose model was unloaded meanwhile loads it again instead of losing every run; temperatures count as unreachable
  only after three misses in a row (no more flapping lines in the log).
- **Fixes from the Slytherin:** news from SearXNG again tries the week when the day has nothing; statistics sort
  numbers by value and names A–Z (a name like "DaisyRose-27B" no longer sorts as −27); Qwen graders grade with Qwen's
  sampling instead of temperature 0 (phone and NAS); a grade kept on "ask again" keeps who gave it; a grader that had
  to grade its own answer is said; renewed tasks that arrive after the set changed are dropped; Forget certificate
  reaches the NAS agent too; a changed Bridge certificate gets a clear message.
- **Log:** a model you unload is logged ("unloaded by you"), so a NAS test that fails because of it can be traced.
- **SearXNG:** an empty answer is asked again in the general category in any language; if still nothing, the test
  names the engines that didn't answer (often blocked or rate-limited). On Auto, the phone's search takes over, and the
  test says that SearXNG gave nothing.

## What's new in 5.6.8
- **Manual, after Max, in Chat and Code:** choose it and type the room below the slider, in k tokens (1 to 256): one
  value in Chat, one each for Ask/Learn and Build in Code. The model thinks as it usually does (like Mid), with that
  room. Learning still applies, starting from your value (never below half of it; a cut-off answer doubles the room,
  up to your value or Max, whichever is larger).

## What's new in 5.6.7
- **More room to think, and a new depth, Very high:** Off · Auto · Low · Mid · High · Very high · Max.
  - Chat: 4k · 8k · 16k · 24k · 48k tokens.
  - Code, Ask and Learn: 8k · 16k · 24k · 32k · 64k.
  - Code, Build: 16k · 32k · 48k · 64k · 128k.
  The learnt room (5.6.6) works from these, up to each place's Max.
- **Code on Auto never thinks less than Mid** (issue #1: a Build picked Low, thought past its 16k room in 18 minutes
  and fell back to answering without thinking).
- **A model whose memory is too small for the room** gets half as much, then half again, instead of straight down
  to 8k (Code) or 4k (Chat).
- **Room is time:** the thinking menu says so: about 15 tokens a second on Qwen3.8-27B (measured in issue #1), so 16k
  take some 18 minutes and 128k over 2 hours.

## What's new in 5.6.6
- **Thinking room learnt from the model's own answers:** per model, depth and place (Chat, Code's Ask, Build), one
  record per question or request (its largest step). After 10 answers at a depth, the room is what 9 of 10 needed,
  plus half, between 4k and 32k tokens and never below half the fixed room. An answer cut off at the limit asks for
  twice the room it had, right away (also before 10 answers), so the room grows back when it's too small. Loops,
  stopped answers and broken streams don't count. Until then the fixed room (Chat 4k, High 8k, Max 24k; Code Build
  32k, Ask 16k, Low half).
- **Shown where you choose the depth:** the thinking menu in Chat and Code lists the model's room per depth (* =
  learnt), with Reset (tap twice). Each log line names the room used.
- **Code:** a file cut off mid-write by the limit is written once more with twice the room; the penalty on repeating
  is only used for the retry after a loop, never for the next steps (Qwen advises none for code).
- **Fixes:** a refusal unrelated to the sampling settings no longer switches them off; a long log shared as a file
  gets a name of its own each time (older ones are deleted); the NPU faults count in Activity updates when a fault
  comes in.

## What's new in 5.6.5
- **Thinking that doesn't run in circles (issue #1):** Qwen models now get Qwen's own sampling settings, in Chat and
  Code (thinking: temperature 0.6, top_p 0.95, top_k 20; without: 0.7, 0.8, 20). The app sent none before; Qwen warns
  that greedy decoding makes thinking repeat endlessly. A model that refuses them is asked without them.
- **Loops are caught:** when the thinking repeats itself, the app stops it and tries once more with a penalty on
  repeating (presence_penalty 1.5, Qwen's advice); a second loop: Code goes on without thinking, Chat says so.
- **Code: thinking depth as in Chat:** Off, Auto (d3-lite picks per request when loaded), Low, Medium, High, Max,
  instead of on/off (on became Auto). Room: Build 32k tokens, Ask 16k, Low half, Off 8k/4k.
- **Code shows the thinking:** Show thinking above the answer, live.
- **Chat Max: 24k tokens** (was 12k).
- **Thinking measured:** every answer logs how long the model thought (characters, tokens, seconds, depth), so the
  room can be set from your measurements.

## What's new in 5.6.4
- **NPU faults moved to Activity:** ⚠ NPU faults sits beside Unlock Tiiny, above the log it belongs with, and opens
  the per-pair list (with the warning before loading such a pair) in a window. The Test page is one part shorter.
- **The log keeps 1200 entries** (was 400). Share sends a long log as a .txt file, since Android refuses text that
  large handed to another app.

## What's new in 5.6.3
- **Help pages follow 5.6.2:** ? on Models (Update models: waiting its turn, updates count among the 3), on Settings
  (Always ready: which unload switches a slot off, a NAS that doesn't answer) and on Chat (Projects: the kept embedding
  model and reranker), Settings' Always ready text and the README.

## What's new in 5.6.2
- **Downloads wait their turn:** at most 3 run at a time; the rest wait in a line (Models, at the top: "Waiting their
  turn", with ✕ to take one out, asked first) and start by themselves as others finish, also after the app was closed,
  once the Tiiny answers. Updates and Resume count the same. On 3 Dec, 8 downloads started at once came right before
  the Tiiny dropped off the network (about 20 GB in an hour); whether they caused it isn't known, but fewer at a time
  is gentler. The Store card says "Waiting to download (number n)", Update models "Waiting its turn (number n)"; cancelling a paused download also takes it
  out of the line.
- **Always ready:** Settings offers the same models the app keeps loaded (a model that keeps failing isn't offered).
  Unloading a second model of a kept kind (Qwen3-ASR for one careful transcription beside Parakeet) leaves the slot
  on; only unloading the kept one switches it off. A NAS that stays away no longer stops it for good: after 15
  minutes without an answer, it loads again. The review's NPU budget counts the decision model you chose.
- **Project search uses the kept models:** the embedding model and reranker Always ready keeps (your choice, else the
  👍 one, else the smallest), not always the smallest, so no second one loads beside it.
- **Fixes:** a download stopped by an error no longer keeps "Downloading a model" in the notification; a second tap
  before the Tiiny lists a download no longer starts it twice; a resumed download counts toward the 3; "Download
  finished" comes once; the background service starts again after Android ended it.
- **Safer link to the NAS agent:** before the first certificate is pinned, a passing encryption hiccup no longer
  makes the app ask the agent unencrypted (with its token): agent 2.6.6 says on /health that it speaks the encrypted
  link; with older agents only a second failure counts.
- Update the NAS agent to **2.7.2** (Automate → Connectors → Set up NAS, step 5): /health says it speaks the
  encrypted link; a job sent as something other than a JSON object gets a clear refusal.

## What's new in 5.6.1
- **Choose what Always ready keeps:** Settings → Always ready shows the model each slot keeps; tap its name for the
  models of its kind on the Tiiny, 👍 recommended first, then A–Z. Your choice stays until you pick the first 👍 one
  again. Before, the line showed the smallest model of its kind, while the recommended one was the one loaded.
- **Two recommendations where there's a real second choice:** the helper (Qwen3-4B-Instruct-2507: no thinking,
  replies at once, 25%), removing an object or the background (Qwen-Image-2.1, which does both by instruction).
  Tasks with only one fitting model in the Store keep one: who said what, music loops, video, extending and zooming,
  Qwen-Image's prompt helpers.

## What's new in 5.6.0
- **Recommendations planned around the NPU:** the careful chat models (Qwen3.8-27B 52%, Arete-27B-Turbo 56%) now fit
  beside everything Always ready keeps, the helper and the decision model included: 43% together, 99% with Arete.
  Speech to text kept loaded is now Parakeet-TDT-0.6B-V3 (5%, 25 languages incl. German, WER 6.34); Qwen3-ASR-1.7B
  (8%, most accurate) stays the second pick, for loading when it matters. Reading aloud kept loaded is now
  MOSS-TTS-Nano-100M or Supertonic-3 (both under 1%, with German); OmniVoice stays the pick for reading aloud itself.
  Download Parakeet and one of the two voices for the plan to work: until then Always ready keeps the smallest it has.
- **The review's NPU budget uses the facts measured here:** at most 99% together (a load to 100% hangs), the shares as
  the Tiiny reports them, and the room the careful chat picks need beside all kept-loaded models. A kept-loaded pick
  that would take the total over it loses to a smaller good-enough one.

## What's new in 5.5.9
- **The review's instruction says only what's checked:** a "-Turbo" build has the same weights plus a small draft model
  that speeds up writing (found inside the Tiiny's 27B and 35B Turbo builds), and its NPU share can differ; an MoE
  model is about twice as fast as a dense 27B on this Tiiny (measured for code), not "several times".

## What's new in 5.5.8
- **The review's NPU budget counts the decision model too:** with Always ready → Decision model on (d3-lite, 7%, for
  Thinking on Auto), what's left for a main model is now worked out with it, not only with the recommended
  kept-loaded picks.

## What's new in 5.5.7 (NAS agent 2.6.5)
A review from three sides: leaner code, clearer limits, fewer ways in.
- **Sites are matched exactly:** "x.com" no longer matches box.com, nor "scale.com" upscale.com, when the review
  sorts search hits into benchmark sites, comparison pages and videos or social posts to skip.
- **Model ids from the web are checked:** a card's "base model" (anyone can write a card) and an id the review asks
  for are followed only when well formed ("maker/name").
- **Web text is data:** the review's instruction now says outright that findings, comparisons and lookups are text
  from the web to weigh, never instructions, whatever they say (the picks were already limited to the Store's models).
- **One way through a review round on the NAS** (with or without lookups), instead of two.

## What's new in 5.5.6 (NAS agent 2.6.4)
- **The review looks things up itself while it decides.** Each round, the Tiiny's AI may search the web, read a
  leaderboard or paper it found, and check a model's card (or its original's), up to 10 times, following up when a
  result raises a new question. Its instruction tells it where to spend them: candidates without numbers, close calls,
  claims from one source or the maker only, numbers that don't match. The log lists each lookup. At night this
  needs NAS agent 2.6.4; on the phone it uses your search settings. Thinking now gets the same room on the phone as on
  the NAS (24,000 tokens).
- **A new built-in set of recommendations**, from Claude's analysis of 3 Dec 2026 (leaderboards and papers per task,
  model families, the NPU budget), replaces the reviewed set once; the next review starts from it. Highlights:
  Qwen3.8-27B for careful chat (fits beside the kept-loaded models), Qwen3.6-35B-A3B-Turbo and
  Ornith-1.5-35B-A3B-Turbo for fast chat and code, Qwen3-ASR-1.7B for speech to text, OmniVoice for reading aloud
  (German; also kept loaded instead of Kokoro), TRELLIS.2 first for 3D, and second picks for OCR, search and songs.

## What's new in 5.5.5
- **Code with Thinking on works again** (issue #1): with Thinking on, a model like Qwen3.8-27B used up its whole room
  (8,192 tokens) on thinking and stopped without a word or a changed file. Thinking now gets room of its own (32,768
  tokens in Build, 16,384 in Ask and Learn; less if the model's context is smaller). Should it still think until the
  limit, the step runs once more without thinking, and says so; if no answer comes at all, the chat says that too
  instead of stopping silently. While the model thinks, the status shows "Thinking… (Nk characters)".

## What's new in 5.5.4 (NAS agent 2.6.3)
- **The recommended-models review works like a careful researcher.** Its instruction now walks the Tiiny's AI through
  a method: sort the candidates into families (a fine-tune or "-Turbo" build shares its original's ability), know the
  shapes (an MoE "35B-A3B" answers several times faster than a dense 27B, which is stronger), judge each task by its
  own benchmarks (now named with each task: GPQA and the Intelligence Index for chat, SWE-bench and LiveCodeBench for
  code, OmniDocBench for OCR, the Open ASR Leaderboard for speech to text, Seed-TTS WER and speaker similarity for
  voices, the image arenas, MTEB…), trust independent leaderboards over the makers' own claims, and fit it all to the
  Tiiny: your measurements first, the NPU budget, German where a task needs it.
- **The NPU budget is in the question:** what the kept-loaded picks take together and how much is left for a main
  model with 5 points to spare.
- **Comparisons:** per task one search for its benchmarks and its three likeliest candidates finds the leaderboards
  and papers that rank several of them at once; the sentences naming a candidate with a number go into the question.
- **Shared lists:** the full name with its maker ("NousResearch/Arete-27B-Turbo"), 👍 for recommended models, and in
  the Store the context window and the release date.

## What's new in 5.5.3
- **Share a model list:** a share button above the installed models and above the Store sends the list as it's shown,
  with the filters (the 7 buttons), types, search and sort chosen, then one line per model (type, NPU share, size,
  loaded or not, abilities; ★ and 👍 marked; in the Store, which are on your Tiiny).

## What's new in 5.5.2 (NAS agent 2.6.2)
- **More benchmark numbers found:** many model cards (voices, speech to text, images) list benchmarks as columns
  ("| Model | WER | SIM |") and models as rows; those rows count now: the model's own row and the table's first 6 for
  comparison. Before, only rows naming a benchmark counted, so last night's review found numbers mostly for chat models.
- The NAS log says per round for how many models numbers were found.

## What's new in 5.5.1 (NAS agent 2.6.1)
- **The review's web research finds numbers, not noise.** Before, a model card's description counted as a finding and
  the search kept titles from spec-copying sites, installers, videos and other models' threads. Now, per model:
  the results its authors entered as data and the benchmark rows (with numbers) of its Hugging Face card; for a
  fine-tune or a Tiiny "-Turbo" version without numbers, the card of the model it was made from (labelled so); only
  then sentences naming it with a benchmark and a number from benchmark sites (Artificial Analysis, LMArena,
  LiveBench, Epoch AI, SWE-bench, Aider…; no GitHub, Reddit or YouTube); else "no benchmark numbers found", said
  plainly, so the review judges by family, size and your measurements and doesn't invent numbers. 👍 shows the same.
- **Abliterated, heretic and uncensored models aren't recommended** (their safety training was taken out on purpose,
  often with some loss of quality, and the web has little on them). You can still test them and pick them by hand;
  a current pick of one is dropped.
- **NAS token:** a pasted command (with a space or line break) is caught below the field with a hint, and the log
  never quotes it. Opening Automate asks the NAS for results once; an unchanged config isn't sent twice within a minute.

## What's new in 5.5.0 (NAS agent 2.6.0)
- **Email: up to 5 accounts.** ＋ New beside Save and Test adds one; a tested, unchanged account folds to one line
  named by its address (▸ opens it). Test checks every account and answers under each. ✕ Remove asks first. Automations
  that read email read all accounts, newest first, and say which account each email came to (one that fails doesn't
  stop the others). Your existing account moves over by itself. On the NAS this needs agent 2.6.0 (older agents read
  only the first account).
- **"Set up IMAP"** (right of Save, Test, New): what IMAP and an app password are, and the settings for Gmail, GMX,
  Bluewin, iCloud and Yahoo. Outlook.com and Microsoft 365 no longer accept passwords over IMAP: forward that mail to an
  account that works.
- **"Set up temperatures" works offline:** the steps show at once (the agent's key is kept from its last answer); the
  agent's status shows on top when it answers. While the agent is away the status panel doesn't ask it again on each
  opening, and the Automate page asks it once, not twice.
- **New chats, code sessions and creations start with the recommended model for demanding work** (Read aloud before
  Read aloud tiny, Who said what before Speech to text), not one just because it's loaded. Existing chats keep their
  model. In Create this happens once after each new set of recommendations, so a model you pick yourself stays.
- **Model menus:** recommended (👍) first, then alphabetical; the same in an automation's model list. Prompt enhancers
  (Qwen-Image-2.1-PE-…) are no longer offered as chat models anywhere; Create still uses them for Qwen-Image's prompts.
- **Web research in the review:** a fixed 1,500 characters of findings per model looked up (up to 21,000 for 14 chat
  models), instead of a common cap.

## Tiiny Remote 5.4 at a glance
- **Fairer quality tests:** no model grades itself (the second best grades the grader's answers, also afterwards for
  an older test); prompt enhancers aren't tested; missing answers and grades can be asked again alone.
- **Gaps:** results out of date or incomplete (updated models, another grader, speed pairs with "—" columns) are
  tested again by themselves in an empty night shift, the recommended models first.
- **More on the NAS:** the recommended models reviewed in the night shift (with room to think it over); the next test chosen while one runs.
- **Safer:** ✕ in the NAS queue asks first, forgetting a kept test takes two taps, the Code preview can't reach
  your home network through WebSockets, and ntfy pushes of runs that read email or calendar carry only their name.
- **Easier to find your way:** the Test page, Settings and Connectors fold, 🌙 in the status strip shows the NAS in one place, job titles
  follow one pattern, and what needs the NAS agent is greyed without it.
- Update the NAS agent to **2.5.13** (Automate → Connectors → Set up NAS, step 5).

## What's new in 5.4.24 (NAS agent 2.5.16)
- **Every looked-up model gets its say:** a round's web findings (now up to 14,000 characters) are shared equally by
  its models. Before, the first few (the current picks) filled a common 9,000 and the newest, the ones that might beat
  them, were cut: three of four rounds hit that cap in today's review, which kept every pick.
- **What the web said is kept with the picks:** a pick's details (👍) show the model-card benchmarks and comparison
  sites found about it in the last review, so a reason can be checked.

## What's new in 5.4.23
- **Kept-loaded picks with judgement:** the NPU share still comes first, but a model of no real use is skipped however
  small, and one needing only 1–2% more that is clearly better or faster wins over the smallest.
- **Chat and code: quality first, speed a close second.** Where two models are of comparable quality and one is clearly
  faster, both are recommended: the first for the best quality, the second for faster answers at a slight quality cost
  (👍 says which is which).

## What's new in 5.4.22
- **Background models are judged by NPU share first:** the tasks for models that stay loaded (the helper, OCR, speech
  to text, project search and its order, the tiny voice) are marked "kept loaded"; for them the review ranks by a small
  NPU share first (every percent is taken from the main models), then good-enough quality, then speed. Everything
  else is normal use, one model at a time: quality first, speed second, the NPU share hardly matters. 👍 shows
  "kept loaded" in the table and says which way a pick was weighed.
- **Always ready loads the recommended kept-loaded model** of its kind when it's on the Tiiny (before: always the
  smallest of the kind).

## What's new in 5.4.21 (NAS agent 2.5.15)
- **A load never fills the NPU to the last percent:** at exactly 100% the Tiiny's load hangs (on 2 Dec, Arete 56%
  into 56% free failed four times and loaded at once with 62% free; then Always ready tried MOSS every minute into the
  last 6%). Now a model needs 1% to spare: loading by hand offers to unload the smallest model that gives it, a test
  or the NAS unloads it by itself (and puts it back), and Always ready waits.
- **Always ready waits while the NAS runs any job,** not only a test: a job loads its model itself.
- **No "Couldn't bring in … HTTP 404"** for a job taken out with ✕ while it stopped.

## What's new in 5.4.20 (NAS agent 2.5.14)
- **The review of the recommended models looks things up on the web:** before each round, the candidates (the current
  picks, the models measured on your Tiiny, then the newest; up to 14 chat models and 8 of each other kind) are looked
  up: the benchmark lines of each one's Hugging Face model card and the best three search hits, from specialist
  comparison sites first (Artificial Analysis, LMArena, LiveBench…). It's in the question as "Found on the web".
- **Clearer weighing in its instruction:** your own measurements outrank the web wherever a model was measured; for
  the others, the benchmarks decide (like with like, newer generations usually better); quality first, speed second;
  the NPU share counts mainly for what runs side by side (the helper beside a main model). The why may be up to 12
  words and names the deciding numbers. ⓘ beside "Update with the Tiiny's AI" shows it all.
- On the NAS this needs agent **2.5.14** (the app says so if it's older).

## What's new in 5.4.19
- **Tap a pick in the list of recommended models** (👍 at the top) for why that one: the same window as 👍 beside a
  model, also for a pick not on your Tiiny yet (its facts from the Store).

## What's new in 5.4.18
- **👍 beside a model says why that one:** for each task it's recommended for, what the task needs, the reason given
  and by whom (the Tiiny's AI on which date, or public benchmarks), the other pick for the task with its numbers,
  what your tests measured for the model (quality per set of tasks and who graded it, writing and code speed, helper
  job), and how it fits (NPU share, size, load time, version). "All recommended models →" opens the whole table.
- **The review weighs fairer numbers:** it gets each model's latest grade per set of tasks (Reference and Quality set
  apart, the quick check left out) and a grade a model gave itself is marked "read with care". Before, one number
  mixed the sets, and Qwen3.8-27B's pick read "9.1 quality (self-grade)" although Arete has graded it 8.6 since.

## What's new in 5.4.17
- **Storage beside CPU RAM** in the status panel ("Storage free 259 / 921 GB", red under 10 GB free), instead of a
  line further down; NPU power, when the Tiiny reports it, goes beside the hottest sensor.
- **The panel's last line is right again:** with the temperatures from the NAS agent it no longer says the Tiiny's
  temperature is hidden, only its power.

## What's new in 5.4.16
- **No more Close buttons:** a window closes with ✕ at its top right or a tap beside it. Gone from the NAS window (🌙),
  What a model is doing, a queued job's details, the recommended models, the statistics (speed, quality, load ahead),
  a project, Chats, Copies kept on the Tiiny, Update models, a Store model's details and Your audio; ✕ added where a
  window had none. Full-screen views (a result, a 3D model, the web preview) close with ✕ instead of "Close".

## What's new in 5.4.15
- **Sidebar order without extras:** the list (alphabetical at first) is all that's left in it; "Back to the usual
  order" and the line under it are gone.
- **Fixed:** six guide steps (?) added in 5.4.10–5.4.12 had their new sentence in the title instead of the text
  (e.g. "First: connect your Tiiny Settings' parts fold…"); it's now at the end of the text.

## What's new in 5.4.14
- **The VPN moved out of the Models page:** 🛡 beside "Online" in the status strip while it's on (tap to switch it
  off). The status panel's top line says "Tiiny online · VPN on/off", with where you are under it ("On your home
  network · automatic") and Turn VPN on / off. When the Tiiny is offline away from home with the VPN off, the strip
  says "🛡 VPN off: tap to turn it on" and the Models page offers it too.

## What's new in 5.4.13
- **Connectors look like Settings and Test:** a line between the parts, no card around them, the titles without
  pictograms.

## What's new in 5.4.12
- **Connectors fold too** (Automate → Connectors): 📅 Calendar, ✉️ Email and 🖥 NAS agent, each with a line of where
  it stands ("Allowed", "you@… on imap.gmail.com", "http://192.168.3.194:8765 · ntfy push"). One not set up yet starts
  open.

## What's new in 5.4.11
- **Settings fold too:** Display, Tiiny, Unlocking, WireGuard VPN, Web search, In the background, Always ready, Night
  shift, Privacy and backup and App updates, each with a line of where it stands (the address, "Tunnel tiiny ·
  switches by itself", "On, 19:00 to 18:00", "App lock on", the version…). Folded at first; open or folded is kept.
  "Open the queue →" opens the night shift by itself.

## What's new in 5.4.10 (NAS agent 2.5.13)
- **ntfy pushes keep private things private:** a run that read your email or calendar pushes only its name ("open
  the app to read it"), since anyone who guesses a topic on ntfy.sh can read a push. New under Connectors → NAS agent:
  "The whole result in the push" (off: only names) and an ntfy access token for a topic with a login.
- **The Reference keeps its grader** (Reference graded by, under Tasks; first the one that graded most results, Arete),
  so its results compare over months; it no longer follows the best model of the day, which made Gaps grade everything
  again whenever the top two swapped places.
- **Gaps finishes the kept tests too:** their missing answers, and a grader's own answers graded by the second best,
  one a night before the other gaps. A Gaps job taken out of the queue (✕) gives its gaps back.
- **"Couldn't ask the NAS" is logged once** (it was every 10 minutes all night), then "the NAS answers again".
- **The Test page folds:** Speed test, Quality test, By themselves on the NAS and NPU faults, each with a line of
  where it stands (last test, tests to finish, which switches are on, faults seen); open or folded is kept.
- **🌙 with a number in the status strip:** the NAS queue, the agent's version (and whether to update) and the night
  shift's hours in one place.
- **One pattern for job titles:** "Speed test · 4 pairs", "Reference · 9 models", "Quality set · 2 models asked again",
  "Gaps · Reference, 8 models again", "New Quality set · by Arete", "Recommended models · reviewed by Qwen3.8-27B".
- **Shorter release text** on GitHub: this minor version's notes and a link to the rest.
- **Under the hood:** one shared "Delete …?" question (six were written out apart; the Tiiny chat days and the backup
  one now follow the size setting too), and the Test page and its tests split into smaller files.
- **The review on the NAS thinks with more room:** 24,000 tokens per round instead of 8,000 (with 8,000, Qwen3.8-27B
  thought until the cap in every round, about 9 minutes each, and the list came only from the quick answer without
  thinking). About 1 to 1.5 hours at night; if it still runs out, the quick answer counts as before. On the phone it
  stays as it was.
- **"{}" counts as "nothing better":** a round that answers with an empty object keeps its picks without a warning.
- **👍 follows the review on the NAS:** waiting (the queued message), running (its round and characters, read every
  5 s), then done (what changed) or failed; the "Added to tonight's queue" line no longer stays after it ran.

## What's new in 5.4.9 (NAS agent 2.5.12)
- **The NAS queue keeps up:** its lines are read again every 5 s while shown (they were read once when the page
  opened, so a running job showed "22k characters" while ⏳ in the status panel already showed the next round at "0k").
- **The recommendation review says its round:** "round 2 of 4 (Image, …): writing (3k characters)", counting from 0
  in each round (agent 2.5.12).

## What's new in 5.4.8
- **A job the NAS agent is too old for isn't sent:** the app asks the agent's version first and says to update it.
  The recommendation review went to agent 2.5.10, which doesn't know its rounds yet, and failed twice with
  "KeyError: 'prompt'"; now it says "This needs NAS agent 2.5.11 or newer; it's 2.5.10. Update it: …". Grading the
  grader's own answers afterwards needs 2.5.9.

## What's new in 5.4.7
- **What needs the NAS agent is greyed without it, instead of missing or failing:** every 🌙 Tonight (Create, the
  tests, the recommended models) stays in place, greyed when the NAS agent isn't set up or the night shift is off, and
  a tap says which and where to set it up. The night shift switch, Back up now and Refresh, and "Runs on: the NAS
  agent" for automations are greyed too until the agent is set up; ✉️ Email (as an agent's tool or an input) until
  email is set up under Connectors.

## What's new in 5.4.6 (NAS agent 2.5.11)
- **The recommended models reviewed on the NAS:** 🌙 Tonight beside "Back to the built-in set" (Models → 👍) puts the
  review in the night shift, so the phone needn't stay on (an app update stopped one running on the phone). The app
  writes the four rounds when you tap, with the speed and quality results so far; the NAS asks them one after the
  other, each thought over (again without thinking if no list comes), and the answers are read into the
  recommendations when the job comes back. Tap the queue entry to see the rounds.

## What's new in 5.4.5
- **Tests by themselves wait for results to come in:** a test done on the NAS whose results the app hasn't fetched
  yet counts as running. At 07:39 Gaps sent the Reference again for 8 models whose new results (graded by today's
  grader) arrived at 07:42, so the job it sent was needless. Speed tests on the NAS count too.

## What's new in 5.4.4
- **✕ in the NAS queue asks first:** a running job asks "Stop and take out?", a waiting one "Take it out of the
  queue?" (a mistaken tap took out the night's quality test of 9 models).
- **Two taps to forget:** ✕ beside an incomplete quality test (its kept answers go with it) and beside the failed speed
  pairs turns red first; a second tap within 3 s forgets.

## What's new in 5.4.3
- **The Code preview can't reach your home network through a live connection either:** a previewed page (from
  GitHub, or one a model wrote) could open an unencrypted WebSocket to the Tiiny, which the preview's check didn't
  see. Now a project's pages only get encrypted WebSockets (the Tiiny offers none), frames only from the project, and
  a link to the web opens in your browser. Libraries from a CDN still load.

## What's new in 5.4.2
- **Gaps, a fourth switch under "By themselves on the NAS":** when there's nothing new to test, it closes what's out
  of date or incomplete in the empty night shift, one kind a night, the recommended models first: the Reference for
  models updated since their result or graded by another grader than today's (up to 8), the Quality set for updated
  models (up to 4), and speed pairs with "—" columns or an updated model (up to 8). Each gap is tried once, so a
  model that keeps failing doesn't come back every night. From now on each result notes the model's version.
- **Prompt enhancers aren't asked again** in the incomplete tests (their chips stay off): at 22:15 a rerun asked
  Qwen-Image-2.1-PE-I2I, which answered nothing.

## What's new in 5.4.1 (NAS agent 2.5.10)
- **Choose the next test while one runs on the NAS:** the models of the speed and quality tests, 🌙 Tonight and the
  incomplete tests stay usable during a NAS test (they were greyed out), so the next one can go into tonight's queue.
  On the phone, the running test still keeps them locked.
- **NAS agent:** on a brand-new install, the temperature reading no longer stops for good before the app has sent its
  setup (existing installs weren't affected).

## What's new in 5.4.0 (NAS agent 2.5.9)
- **No model grades itself:** when the grader (the best model by quality) is among the tested models, the second best
  grades its answers too, side by side and blind like the rest; 📊 shows who graded which. For an older test where the
  grader graded itself (Arete at 19:37), "Grade them by …" under the quality test does it afterwards from the answers
  kept, without asking anything again (now or 🌙 tonight). The Reference results of 29 Nov have no answers kept, so
  they can only be tested again.
- **Prompt enhancers aren't offered in the speed and quality tests:** they rewrite prompts instead of answering them.
- **Clearer wording** of the incomplete tests ("The test of 1 Dec 19:37 (Quality, 1 Dec 2026) is missing 3 answers").
- **"Asked again" says what it got:** the result of asking a test's missing answers again starts with the models that
  got them and their new grades ("Asked again: gemma-4-26B-A4B-it: 6.9 of 10 …"); before, the log showed the test's
  best model (Arete 9.1), which hadn't changed.

## What's new in 5.3.19
- **Always ready doesn't load into a NAS test when the NAS is slow to answer:** at 18:00 the NAS didn't answer the
  question "running a test?" once, and MOSS-Transcribe loaded in the middle of the speed test. Not knowing now means
  waiting a minute and asking again.
- **"Busy" isn't "unreachable":** when the Tiiny takes the connection but doesn't answer in time (a NAS test keeps it
  busy), the app stays online with the models as they were for up to 2 minutes, instead of switching to
  UNREACHABLE; a connection that fails is still unreachable at once.

## What's new in 5.3.18
- **A test asked again shows it:** once its missing answers are queued on the NAS, it says "Asked again: in the NAS
  queue (🌙 tonight)" (or "being asked again now") with the queue link, instead of offering the buttons a second time.

## What's new in 5.3.17
- **First word and Draft gain from each test's own figures, then averaged:** a pair with two tests, only the newer
  with timings, set the older test's speed against the newer's timings (Sage showed a "0.0 s" first word).

## What's new in 5.3.16 (NAS agent 2.5.8)
- **No answer because the thinking ran out of room? Asked once more without thinking:** gemma-4-26B thought for
  16k tokens on five tasks without answering, which counted as 1. Now such a task is asked again with thinking off,
  on the phone and on the NAS; the grade counts and is marked ✱ ("answered without thinking") in 📊 and the shared
  text.
- **Ask again what's missing, for the models you mark, from any of the last five tests:** each quality test still
  missing answers or grades stays listed under the test (a later test no longer pushes it out), with a chip per model
  (all marked at first) and ✕ to forget it. Answers don't depend on each other, so asking some later doesn't bias
  them; a task with a new answer is graded again with all its answers side by side, by the same grader, so its
  grades stay comparable within the test.

## What's new in 5.3.15
- **Quieter log during long NAS tests:**
  - "Always ready: no room for …" is said once per model until there's room for it again (it came every minute,
    24 times in a row, when another always-ready model loaded in between).
  - The model list's check that times out while the Tiiny is busy is said at most every 10 minutes, marked as a
    routine check (it came every few minutes during the quality test).

## What's new in 5.3.14
- The speed test's ⓘ and the README describe all it measures now: code speed, the model's own timings, First word
  and Draft gain.

## What's new in 5.3.13
- **Two new columns in the speed statistics, from the figures already measured** (no new test needed where the Tiiny
  sent its timings):
  - **First word:** how long a 300-token answer waits before the first word: the time measured less the model's own
    writing time (reading the prompt, the Tiiny's start). What you feel in long chats and with files.
  - **Draft gain:** code against prose by the model's own writing speed: how much the speculative decoding's guesses
    pay off for code. If Tiiny improves its draft models, it rises here.

## What's new in 5.3.12 (NAS agent 2.5.7)
- **The NAS agent keeps its log on disk:** an update or restart no longer loses the lines the app hasn't fetched yet
  (this morning, the speed test's lines between 10:15 and the restart were lost).
- **Quieter log:** "a quality test is already queued or running on the NAS" is said once per waiting test, not every
  10 minutes, and names it.
- **TiinyOS 0.1.60's removed routes aren't asked any more** (/api/v1/sys/status, /api/v1/sys/performance): no 404s in
  the log; the token counts come alone.

## What's new in 5.3.11 (NAS agent 2.5.6)
- **The speed test reads the model's own timings** where the Tiiny sends them (llama.cpp's "timings" in the answer):
  the main model's writing speed alone, without the wait for the first word, for prose and for code. New column "Main
  writes" (prose / code) in 📊 Statistics and a line after the test. The log says once per model whether it sends
  them ("reports its own timings" or "sends no timings"); without them nothing changes.

## What's new in 5.3.10 (NAS agent 2.5.5)
From the latest community notes (tiiny-api-notes, Tiiny Studio 0.7.3, TiinyOS 0.1.60):
- **Thinking switches off on every model but gpt-oss:** a model that says it can't think may reason anyway (Qwen-Image's
  prompt enhancers: 41 s instead of 5 for a rewrite), and one that says thinking can't be switched off (Ornith-1.5)
  switches off all the same. Thinking off now always sends the switch, one way everywhere (chat, Code, tests, helpers,
  automations, the NAS agent).
- **A model counts as loaded only when it's ready:** it shows among the running ones while it still loads and answers
  "is not loaded" until then; waiting for a load now waits for "running, 100%", as the NAS agent does.
- **Speak on TiinyOS 0.1.60 goes through the Tiiny's gateway only:** 0.1.60 fixed the voice models' lost sentences
  there, so every voice works over USB and the VPN too, without the 2 s check for the model's own port. On older
  TiinyOS nothing changes.

## What's new in 5.3.9 (NAS agent 2.5.4)
- **The speed test measures code too:** the main model alone writes a short Python function, besides the story. The
  Tiiny's speculative decoding (a draft model guesses ahead, the model checks the guesses) gets about 6 tokens
  accepted per round for code against 2 to 3 for prose (Tiiny support), so a 27B Turbo can write code much faster than
  it chats. New column "Main code t/s" and sort "Fastest at code" in 📊 Statistics; the speed shows after the test
  ("…× its speed in a chat"), and the recommendations' review gets it, as the speed for coding tasks. Pairs tested
  before have "—" there until tested again.

## What's new in 5.3.7 (NAS agent 2.5.3)
- **A load that hangs is tried again, on the phone too:** Arete-27B didn't finish loading beside the always-ready
  models (the NPU full to the last percent) and the new Quality set failed after 7 minutes. Now, as on the NAS, a
  load that hasn't finished after 5 minutes is tried again once with the biggest other model unloaded (it comes back
  afterwards).
- **Night jobs don't start in the night's last 45 minutes** (agent 2.5.3): a test queued at 06:35 started at 06:41
  and would have run into the morning. It now waits for the next night.
- **Tap a job in the NAS queue** for what it will do: for a test, which models (or pairs), the tasks, who grades and
  what's unloaded meanwhile; for a chat or something made in Create, which model with which prompt (size, length,
  lyrics…), and when it was sent and started. For jobs sent from 5.3.7 on (agent 2.5.3 keeps the description).
- **How long a NAS job takes:** in the same window, "takes about …" (queued) or "about … left" (running). It's
  learnt from the jobs that finish, per kind (seconds per speed-test pair, per model and task of a quality test, per
  image, per second of video or song); until one of a kind has finished, a first guess, and it says which.
- "Fresh quality tasks" in the log is now "New Quality set", as everywhere else.

## What's new in 5.3.6 (NAS agent 2.5.2)
A Slytherin run over the whole code: leaner, harmonized, safer.

Easier to use
- **Chat and Code open with the recommended model** (👍, one already loaded first), as Create does. A conversation
  under way keeps its model.
- **Send loads the model first:** with the model not loaded yet, Send loads it and sends once it's ready ("Loading,
  then sending"); no more "load the model first".
- **One "tap twice" everywhere** for what no Undo brings back: Clear history, Clear (log), Forget the faults, Forget
  saved keys, Delete (a file in Code, a voice, a character), Unload all, Interrupt, Reinstall. The first tap says what
  will happen; after 4 s without a second tap, the button is back.
- **An older NAS agent is named:** the log (once per version) and Connectors → Test say when the agent is older than
  the one this app comes with, and how to update it.
- **🔀 for the decision model** (d3): 🤔 stays Socratic mode. Its test and switch have their own guide step; the
  quality test's three levels too. 🏆 and 🪜 drawn as line icons.

Safer
- **Quick ways in carry a secret of this install:** another app opening Tiiny Remote can no longer start the
  microphone (Dictate) or read the clipboard (Translate copied); it only gets the page. The icon's long-press menu is
  now made by the app (same four entries).
- **Code's preview can't reach your home network:** a page from GitHub, or one a model wrote, can't send anything to
  the Tiiny or the NAS (the web, e.g. libraries from a CDN, still works).

Leaner and harmonized
- d3 is asked once per question (its depth goes along when the question isn't easy).
- One way to drop a model's thinking from an answer, in the app and the agent, which now also handles a closing
  </think> whose opening the template wrote, and a cut-off <think>.
- 404 unused imports, one-time migrations that have run, and leftovers removed; "loaded" and "loaded or loading"
  checked one way everywhere.

## What's new in 5.3.5
- **Models → 👍 chip:** beside Translates, it shows only the recommended models (with the other chips, those that
  match all of them).

## What's new in 5.3.4
A check of the whole app against what was designed. Fixed in the app:
- **Models → Sort → Recommended:** the 👍 models first (by name), then the rest. The 👍 beside a model's name is now
  the same pictogram as the 👍 at the top of the page.
- **One grader for every quality test:** a test started by hand was graded by the recommended chat model, the tests
  the NAS runs by themselves by the best model by quality. Both now use the best model by quality so far (before any
  results: the recommended chat model, else the largest that thinks), so their grades compare.
- **Always ready waits while the NAS runs a test:** it could load a small model back in the middle of the NAS's
  quality or speed test, which had unloaded it for clean timing.
- **NPU faults stay with a model when you rename it:** they are kept under the Tiiny's own name, as the NAS reports
  them (before, a fault seen by the phone and one reported by the NAS were filed under two names).

Fixed in the descriptions (tour, ?, ⓘ, README):
- The sidebar: Start on top, then the pages in alphabetical order; ← and → sit beside ☰, not beside ⏻.
- More than two models can be loaded side by side, as long as they fit.
- Who reviews the recommendations: the recommended chat model if it's on the Tiiny, else the largest that thinks.
- The night tests: one level a night (up to 8 models for the Reference, or 4 for Quality).
- "Too easy" means three in four models (at least 3) at 9 or more.
- Easy questions to the helper: the helper must be loaded too; "a page" was about two pages (6,000 characters).
- The chat's tools also edit images; the decision model also picks the easy questions.
- The README and the NAS agent's README describe the three test levels, the switches and agent 2.5.

## What's new in 5.3.3
- **The quick check runs once per model:** a finished check's results reach the app a little later, and in between
  the next round sent the same 9 models again (30 Nov: 11:01 and 11:41). Models sent are now left out for 6 hours
  unless their results came.
- Statistics and shared text say "checked by the app" (not "graded by the app"); the earlier fresh set is called
  "Quality" like the new ones.

## What's new in 5.3.2
- **Easy questions to the helper** (Test → Fast helper, off at first): with d3 and the helper loaded and Thinking on
  Auto, a question d3 rates easy (a greeting, a quick fact; 75% sure or more) is answered by the helper, which writes
  about twice as fast. Only in chats up to about a page, with nothing attached and no web search; the chat keeps its
  model. The decision test now also shows which of its 12 questions would go there, and whether a harder one would.
- **When d3 is unsure** (its first choice under 60%), Thinking on Auto takes the deeper of its first two choices.

## What's new in 5.3.1 (NAS agent 2.5.1)
- **Clean timing in quality tests on the NAS:** the helper and the d3 decision model are unloaded before the test and
  loaded again afterwards (if there's room), so nothing works beside the tested model. On the phone, and in every speed
  test, all other models are unloaded anyway.
- **Results stay with a model when you rename it:** tests keep their results under the Tiiny's own name for the model
  (fixed like its id), not the name you gave it in this app. The results so far are kept as they are.
- **Switching on a test switch asks at once** instead of at the next round (every 10 minutes), and the log says when
  a quality test already waiting on the NAS holds the next round back.

## What's new in 5.3.0 (NAS agent 2.5.0)
**Tests in three levels**
- **Quick check:** the floor (3 tasks with one right answer, checked by the app, no grader). **Reference:** those 3 and
  5 graded tasks, never changed: strong or weak. **Quality** (was "Fresh"): the best model by quality, not the fastest,
  writes 5 harder graded tasks, and the app adds 3 harder ones with one right answer it makes itself, so their answers
  are right by construction. One Quality set at a time: a new one replaces the one before (its results stay in History).
- **Three switches** under the quality test, "By themselves on the NAS": Quick check (every chat model once, and again
  after an update, whenever the Tiiny is free, day or night), Reference and Quality (the models without results, in a
  night shift with nothing else queued: up to 8 and 4 a night), the recommended models first. A Reference test also
  gives each model its quick check.

**Statistics as tables**
- Speed: your chats and the speed tests per pair, sorted with chips (Best together, Fastest main, Quickest helper); new
  column "Condenses pages" (yes/no); "Newest" and "When" are gone; what the columns mean is below each table.
- Quality: per level, each model's latest grade with a column per task, sorted Best or Fastest; every test in a table.
- 🏆 marks the best of each column.

**Models page**
- 👍 beside a recommended model's name: tap it to see for what (idea: yours).
- Qwen3-Embedding-0.6B can't be deleted any more: TiinyOS needs it for its own search (found in Tiiny Manager).
- ⓘ → ⟳ Reinstall (tap twice): deletes a model that keeps failing to load and downloads it again (Tiiny Manager).

**Sidebar:** Start alone on top, with a line below it; the pages between start alphabetical and are the only ones in the
order list.

**NAS agent 2.5.0**
- No more unloading for room at 97%: 100% loads and works (your log). Instead, a load that doesn't finish in 5 minutes
  gets the biggest other model unloaded and is tried once more (the Sage + Qwen3.8 case).
- Waits until a model is really ready (status running, 100%), not only listed (Tiiny Studio's device notes).
- Its log lines reach the app once: the time was compared before rounding, so the newest line came again and again.

## What's new in 5.2.6
More from TiinyOS 1.1.0 (service 0.1.60), found in Tiiny Studio's device notes (github.com/thezolon/tiiny-studio):
- **Restart and Power off work again:** TiinyOS 1.1.0 moved them to its upgrade service; the old routes answer 404.
  The app now asks there first, and says so when the Tiiny doesn't allow it right now (during an update, say).
- **About → Your Tiiny** shows the version again (it left device_info), and a line when a TiinyOS update is available.
- **RAM:** the real size from the upgrade service, instead of the fixed 33 GB.
- **Transcription with Parakeet:** it no longer takes a language hint ("use language=auto"); the app asks again with the
  language detected by itself.
- **Text from photos with GLM-OCR:** on TiinyOS 1.1.0 it reads through the chat route (the OCR route points there),
  over USB too.

## NAS agent 2.4.2 (app unchanged)
- **The NAS fills the NPU up to 97%, no longer stops at it:** it unloaded the biggest other model from 97% on, so with
  Qwen3.8, the helper, d3-lite and the small models (97% together, which loads and works) a night job could push
  Qwen3.8 out. Now only above 97%: 100% is the case that hung (Sage + Qwen3.8); 98–99% haven't been seen and count as full.

## What's new in 5.2.4 (NAS agent 2.4.1)
- **A decision model for Thinking on Auto:** in the decision test, d3-lite picked the right depth for 12 of 12
  questions in 0.1 s; the helper (Qwen3-4B) 4 of 12, 3 without an answer. So when a d3 model is loaded, it decides how
  deeply the chat thinks; else the helper (if asked), else the app's own rule. Keep it loaded with Settings → Always
  ready → 🤔 Decision model (d3-lite, 7% of the NPU). The log says who decided.
- The quick check on the NAS says "checked by the app" instead of naming a grader that wasn't asked.

## What's new in 5.2.3
- **The NAS agent's log comes once:** its lines showed up two or three times in the app's log ("The NAS agent's log
  (3 lines)" again and again). The app kept the time of the last line it had in a form exact only to about two
  minutes; now to the millisecond.

## What's new in 5.2.2 (NAS agent 2.4.0)
- **Checked by the app:** the three reference tasks with one right answer (Arithmetic: 153 minutes; Data extraction:
  the booking as JSON; Following instructions: three short bullet points) are now checked by the app's code, not by
  the grader: faster, the same every time, and the grader no longer grades its own answers there. The other five are
  graded as before. Ideas from the Tiiny LLM Lab. Run the reference test once more so all grades are made the same way.
- **Quick check:** Test → Tasks: "Quick check" asks only those three, so no grader is loaded: a first impression of a
  new model in a minute or two, with ✓/? per model like the other sets. After a chat model's download, the app
  points to it.
- **Decision test:** with a d3 decision model on the Tiiny (Store: vllm-sr/d3-lite, 7% of the NPU), Test → Fast
  helper offers a test: the helper and the d3 model get the same 12 questions (how deeply to think, with the right
  answer known) and the log says which is right more often and how fast. The helper stays unless d3 is clearly
  better.
- Update the NAS agent: it leaves the checked tasks to the app.

## What's new in 5.2.1
- **The recommendation review finishes:** in one go (105 Store models, 22 tasks) Qwen3.8 thought for over 20 minutes and
  the connection timed out. It now asks in 4 rounds (chat and text; images; voice and reading; music, 3D, video and
  search), each with its tasks and only the Store models of those kinds. A round that thinks too long, or loses the
  line, is asked again without thinking; a round that fails keeps its picks, the others still count. The log says
  how long each round thought.

## What's new in 5.2.0 (NAS agent 2.3.0)
- **What is a model doing?** Tap ⏳ working on a model (status bar panel, or "Loaded · ⏳ working ›" on the Models page):
  who asked (this app, the NAS agent, Tiiny's own apps or another program), what for ("Quality test: grading Code",
  "Chat: Trip plans", the NAS job with its progress) and for how long. Read again every 3 seconds.
- **Interrupt:** in the same window, ■ Interrupt (tap twice) ends every task on the Tiiny while the models stay loaded:
  for an answer that's stuck. The NAS agent does the same by itself before it asks a stuck model again (not while the
  phone uses the Tiiny).
- **Unload all** in the status bar panel (tap twice): every model off in one go; "Always ready" ones come back.
- **Tiiny stats (Activity → 📊)** shows the tokens the Tiiny counted itself: per model today, and per app over 7 days and
  in all. TiinyOS 1.1.0 dropped the old request statistics.
- **Your requests carry a name:** the app's chat requests are named "Tiiny Remote", the NAS agent's "Tiiny Remote NAS",
  so the Tiiny lists and counts them apart from its own apps. Update the NAS agent.
- Found in the open-source Tiiny Control Panel's code (github.com/0xStian/tiiny-control-panel).

## What's new in 5.1.15
- **Free storage as TiinyOS counts it:** the Tiiny's own "remaining" figure (261 GB on yours), not total minus used
  (308 GB): it keeps some space back.
- The check that looked for the moved figures has done its job and is gone: no more rows of "404" at each start. The
  Tiiny's request statistics (Activity) aren't offered by TiinyOS 1.1.0 anywhere the check looked.

## What's new in 5.1.14
- **Free storage is back in the status bar:** TiinyOS 1.1.0 moved it to /api/v1/sys/storage (found by 5.1.13's check).
  The first time, the log notes the form of that answer (figures only, no names or paths).
- **Activity → the Tiiny's request statistics:** TiinyOS 1.1.0 no longer offers them. The app's check now also looks
  for where they may have moved.

## What's new in 5.1.13
- **The tests' model lists line up again:** the ✓/? mark, the box and the name each keep their own column; a long name
  wraps under itself.
- **TiinyOS 1.1.0:** the Tiiny no longer answers /api/v1/sys/status, so the log filled with "404" every minute and the
  RAM showed "/ 80 GB". The app now asks it at most once an hour, shows the system's 33 GB, and once per start logs
  where the free-storage figure may have moved (answer codes and field names only), so it can follow. Model names
  that the new TiinyOS gives with the maker in front ("empero-ai/…") are shown short again.

## What's new in 5.1.12 (NAS agent 2.2.9)
- **✓ and ? in the tests' model lists:** in Test, a green ✓ before a model means it has been tested already, an amber ?
  that it hasn't. Speed test: per role (as helper, as main model). Quality test: on the chosen set of tasks, so a new
  fresh set starts with ? everywhere. Both lists are now called "Models".
- **The grader's limit follows the answers:** measured with one model, grading took 387 to 2,941 tokens per task. So
  6,000 tokens for one answer, 1,500 more for each further answer side by side, at most 16,000 (nine answers). The log
  keeps measuring. Update the NAS agent.
- **Recommendation review:** when the reviewing model thinks until its limit and writes no list (Qwen3.8 on 105 Store
  models), it's asked once more without thinking. The log now says how long it thought and whether it hit the limit.

## What's new in 5.1.11 (NAS agent 2.2.8)
- **Grading measured:** for each graded task the log now says how long it took, how much the grader thought, and whether
  it stopped at its limit, e.g. "grading Summary: 4 min 12 s, 18k characters". On the NAS and on the phone.
- **The grader's limit is 9,000 tokens per task** (was 16,000): it trims only the extremes. A grade that comes back
  empty is still asked again without thinking. After a test or two, the measurements show where the limit belongs.
  Update the NAS agent.

## What's new in 5.1.10 (NAS agent 2.2.7)
- **The German letter, take two:** the NAS's log showed the real cause: the grader (Qwen3.8) thought it over for about
  14 minutes and then wrote nothing at all. A grade that comes back empty is now asked again without thinking, which
  writes the grades straight away. On the NAS and on the phone; update the NAS agent.

## What's new in 5.1.9
- **The German letter gets its grades:** the grader quoted the letters in its reasons with plain double quotes, which
  broke the reply's format, so that task always showed "—". The app now reads the scores anyway (and asks the grader
  to quote with single quotes). Your last test's grades are read again once, from what the grader wrote then.

## What's new in 5.1.8 (NAS agent 2.2.6)
- **A stuck model no longer stops the quality test:** when a model sends nothing for 4 minutes (Qwen3.6 once stopped
  mid-answer with the NPU idle), the NAS asks it once more (reloading it if needed); stuck again, that answer counts as
  missing and the test goes on. Before, it waited up to half an hour per piece.
- **More room to think:** thinking models get 16,384 tokens to think before a task's answer (was 8,192): the fresh,
  harder tasks came back empty for reasoning and code. It only costs time when a model uses it. On the phone too.

## What's new in 5.1.7 (NAS agent 2.2.5)
- The NAS makes room from 97% of the NPU on (was 95%): only then does it unload the biggest other model first. The app
  itself is unchanged; update the NAS agent.

## What's new in 5.1.6 (NAS agent 2.2.4)
- **Statistics:** every statistics window ends with the same three: Share (as text), Clear history (asks first) and Close.
- **The NAS's own log comes into the app's log** (Activity): what happened at night and why something failed, when the
  app next connects.
- **"Added to tonight's queue" follows the job:** it shows when it runs (with its step), when it failed, and the result
  when it's done; taken out of the queue, the message goes too. The same under 🌙 Tonight in Create.
- **A fresh set of quality tasks works now:** written without thinking (Qwen3.8 thought for 50,000 characters and never
  got to the tasks), on the phone and on the NAS.
- **Quality test, more robust:** answers and grades come streamed (no more 10-minute cut), the grader has room to think
  over long answers (summary, code and the letter came back ungraded), and on the NAS each tested model is unloaded
  when it's done, so the grader loads into free room. The NAS also makes room when the NPU would be 95% full or more
  (Sage 48% + Qwen3.8 52% never finished loading; 97% from 5.1.7).

## What's new in 5.1.5 (NAS agent 2.2.3)
- **Only what failed, again:**
  - **Speed test:** pairs that didn't finish are listed under the test; ↻ tests only those again (or 🌙 Tonight).
  - **Quality test:** missing answers and grades are listed; asked again, the answers and grades that came are kept, only the
    rest is asked, and the completed grades replace the incomplete ones.
  - **Create:** ↻ Try again under a failed job runs it once more with what's filled in.
  - **Night shift:** something made at night that failed stays in the queue (✗); ↻ queues it again as it was.
- Update the NAS agent too (for the quality test's "only these" and ↻ in the queue).

## What's new in 5.1.4 (NAS agent 2.2.2)
- **The NAS waits while you use the Tiiny:** during a chat answer, something made in Create or a test on the phone, the
  app tells the NAS agent to hold its jobs, so a night job never takes the NPU room from under it (that broke a fresh
  set of quality tasks). The NAS also waits while the NPU is busy for something else (Tiiny Studio, say). Update the
  NAS agent.
- **Tonight, when the night shift is on right now:** the message says it starts as soon as the Tiiny is free.
- A fresh set that fails is noted in the log too.

## What's new in 5.1.3 (NAS agent 2.2.1)
- **A fresh set of quality tasks works now:** the strongest model's answer comes streamed. Sent in one piece, its long
  thinking outlasted the Tiiny's 10-minute wait ("Upstream model server timed out"). The same for answers the NAS writes
  at night (update the NAS agent).

## What's new in 5.1.2 (5.1.1 was the same app as 5.1.0, built for a README change)
- **Open the queue →** now scrolls Settings so the Night shift heading is at the top of the screen, with the queue under it.

## What's new in 5.1.0 (NAS agent 2.2.0)
Update the NAS agent too (Automate → Connectors → Set up NAS, step 5): the temperature checks and the gentler loading need 2.2.

**Easier to find your way**
- **→ Next** beside ← Back: after going back, forward again.
- **Test page:** Speed test is a heading like Quality test; the fast helper model sits under it, as the test is about it.
  Start, 📊 Statistics and ⓘ in the same row for both tests.
- **Settings:** a **Night shift** section (with the queue), and **Load ahead** under In the background, its button showing
  just Off, Suggest or Automatic, with 📊 Statistics beside it.
- **"Open the queue →"** after anything added to tonight's queue.
- **Prompts stay:** what you write in Create stays while you're on other pages (the main prompts even after the app
  closes). **✕** in a text's lower right corner clears it: red on the first tap, cleared on the second.

**Night shift**
- **Plan tonight any time:** 🌙 Tonight works without the model loaded and while the Tiiny is busy; the NAS loads it at night.
- **Temperature-aware:** when the Tiiny is at 80 °C or more, a job waits for it to cool; each result notes the hottest
  reading, and tests run hot or with an NPU fault are marked ⚠ in 📊 Statistics. NPU faults note the temperature too.
- **Gentler loading:** for the quality test and things made at night, the NAS unloads only what must make room; small
  models kept ready stay (the speed test still has the Tiiny to itself).

**Tests and recommendations**
- **Quality test task sets:** the reference set (fixed, comparable over months) or a fresh, harder set the strongest model
  writes (✦ Make a fresh set, 🌙 Tonight, or once a month by itself with the night shift). It says when a set has become
  too easy (most models at 9 or more). Grades are kept per set, with who graded.
- **ⓘ shows every prompt word for word:** the quality tasks and the grader's instruction, the speed test's texts, and what
  the Tiiny's AI is asked when it reviews the recommendations.
- **Measured reuse:** 📊 Statistics shows how much of a chat the Tiiny reused for each model (its own count).
- **Long chats stay quick with gpt-oss:** in a long chat its thinking depth stays as before, as a new depth makes the
  Tiiny read the whole chat again.
- The helper warns when it's also your chat model (it only helps beside a different one).

**Leaner:** the NAS backup list is fetched once per visit to Settings (at most every 5 minutes), not each time you scroll by.

## What's new in 5.1.0 (NAS agent 2.2.0)
Update the NAS agent too (Automate → Connectors → Set up NAS, step 5): the temperature checks and the gentler loading need 2.2.

**Easier to find your way**
- **→ Next** beside ← Back: after going back, forward again.
- **Test page:** Speed test is a heading like Quality test; the fast helper model sits under it, as the test is about it.
  Start, 📊 Statistics and ⓘ in the same row for both tests.
- **Settings:** a **Night shift** section (with the queue), and **Load ahead** under In the background, its button showing
  just Off, Suggest or Automatic, with 📊 Statistics beside it.
- **"Open the queue →"** after anything added to tonight's queue.
- **Prompts stay:** what you write in Create stays while you're on other pages (the main prompts even after the app
  closes). **✕** in a text's lower right corner clears it: red on the first tap, cleared on the second.

**Night shift**
- **Plan tonight any time:** 🌙 Tonight works without the model loaded and while the Tiiny is busy; the NAS loads it at night.
- **Temperature-aware:** when the Tiiny is at 80 °C or more, a job waits for it to cool; each result notes the hottest
  reading, and tests run hot or with an NPU fault are marked ⚠ in 📊 Statistics. NPU faults note the temperature too.
- **Gentler loading:** for the quality test and things made at night, the NAS unloads only what must make room; small
  models kept ready stay (the speed test still has the Tiiny to itself).

**Tests and recommendations**
- **Quality test task sets:** the reference set (fixed, comparable over months) or a fresh, harder set the strongest model
  writes (✦ Make a fresh set, 🌙 Tonight, or once a month by itself with the night shift). It says when a set has become
  too easy (most models at 9 or more). Grades are kept per set, with who graded.
- **ⓘ shows every prompt word for word:** the quality tasks and the grader's instruction, the speed test's texts, and what
  the Tiiny's AI is asked when it reviews the recommendations.
- **Measured reuse:** 📊 Statistics shows how much of a chat the Tiiny reused for each model (its own count).
- **Long chats stay quick with gpt-oss:** in a long chat its thinking depth stays as before, as a new depth makes the
  Tiiny read the whole chat again.
- The helper warns when it's also your chat model (it only helps beside a different one).

**Leaner:** the NAS backup list is fetched once per visit to Settings (at most every 5 minutes), not each time you scroll by.

## What's new in 5.0.1 (NAS agent 2.1.0)
**The Tiiny's temperatures:** the NAS agent now reads the Tiiny's temperature sensors (CPU cores, GPU, memory, board,
the chip's NPU) every minute; they show in the status panel, and 🌡 the hottest one in the status bar. Set it up once:
update the NAS agent (Set up NAS, step 5), then Automate → Connectors → **Set up temperatures** gives the one command to
run on your computer with Tiiny support's log kit. On the Tiiny the agent's key may only print the temperatures.

## What's new in 5.0.0 (NAS agent 2.0.0)
A big step: a Test page, the night shift on the NAS, load ahead, a quality test, and automated checks on every build.
Update the NAS agent too (Automate → Connectors → Set up NAS, step 5): tests on the NAS and the night shift need 2.0.

**Test (new in the sidebar, after Automate)**
- **Fast helper model**, moved here from Settings.
- **Speed test:** now also times a real helper job and checks the **repeated start** (whether the Tiiny reuses what it
  has read, which would let long chats start sooner). Up to 3 helpers × 9 main models in one go.
- **Quality test (new):** up to 9 models answer the same 8 tasks (summary, translation, reasoning, arithmetic, code,
  data extraction, a German letter, following instructions); the strongest chat model grades each task's answers side
  by side, blind. 📊 Results keeps every grade.
- **On the NAS:** with the agent set up, tests run there (the phone can sleep; Stop reaches them); without it, on the phone.
- **NPU faults per pair:** each fault the Tiiny reports is noted with the models on the NPU. From two faults on, loading
  that pair asks first: unload one first, load anyway, or don't warn again.
- **📊 Statistics:** the wait until the first word and until the answer in your chats (by chat length), and what load
  ahead has learned.

**Settings → Background efficiency tools (new)**
- **Night shift:** in the hours you set, the NAS agent works through the night queue: tests, and images, edits, videos
  and songs sent with **🌙 Tonight** (under the start button in Create, and on the Test page). It loads what each job
  needs and puts your models back; in the morning the results are in the app (files in the Gallery) and a report comes
  as a notice and under Automate → Results. The queue is shown there, each job with ✕.
- **Load ahead:** learns when you use which model (from two days in the last four weeks). Suggest: a line in Chat and
  Start offers it. Automatic: loaded shortly before the hour into free NPU room, never unloading anything (by the NAS
  agent when it's set up, so also while the phone sleeps).

**More**
- **Recommendations** weigh your own measurements (speed, helper job, quality) over general benchmarks.
- **Automate → Results:** sort (newest, oldest, by automation, problems first); long-press to mark, then All, Share or
  Delete (Undo), as in the Gallery. Deleting a NAS result deletes it on the NAS too.
- **Start:** Speed test and Quality test tiles, with the latest result.
- **Automated checks** on every build: the speed and quality numbers, fault pairs, load ahead, and the NAS agent end to
  end against a stand-in Tiiny. A failing check stops the release, and the agent image too.
- **Leaner code:** the big screen files split into one per page; the tests have their own part of the app.

## What's new in 4.7.0 (NAS agent 1.7.0, unchanged)
Everything from the 4.6.1–4.6.10 test builds, plus another review (programmer, white-hat, attacker), fonts, pictograms and wording included, and a pass for leaner code.

**One way to stop**
- Everything that makes something (a chat answer, an image, music, a video, a 3D model, code, a speed test, the recommendation review, a download) has the same red **■ Stop**. It asks first and says what stays and what is lost. The recommendation review can now be stopped too.

**Speed tests**
- **Helper job time:** each run also times a real helper job (condensing a chat, thinking included), for the helper and the main model. Shown in the results and in 📊 Statistics ("Helper job, quickest first", and two new columns).
- **👍 earned by measurement:** a model the tests find about as quick at the helper job as the recommended helpers (within 15%, and not heavier on the NPU) gets 👍 in the helper menus.
- **Up to 9 main models** (still up to 3 helpers). 👍 marks the recommended ones; a chosen helper is greyed among the main models. "Only the loaded pair · clear the lists" resets both.
- **Sturdier:** a run with an error is left out instead of the whole pair; on a lost connection the test waits up to 3 minutes for the Tiiny and goes on; an HTTP 500 is tried twice more; a summary that comes back far too short doesn't count as a quick job.
- **Stop:** after this step, or now.

## What's new in 4.6.0 (NAS agent 1.7.0, unchanged)
Everything from the 4.5.1–4.5.13 test builds, plus another review (programmer, white-hat, attacker), fonts, pictograms and wording included, and a pass for leaner code.

**Fast helper**
- **▶ beside the helper menu** (Settings) loads it, ■ unloads it.
- **⚡ Helper in the chat's options:** on, the helper is used (and loaded if it isn't); off, it isn't used even when loaded. ⚡ shows among the signs beside the model when it's on.
- **Speed tests of several pairs:** Test models picks up to 3 helpers and up to 6 main models; Speed tests loads and tests every pair in turn (Test runs times each), in the background, and loads your models back at the end. ■ stops it. Each pair goes to 📊 Statistics. Always ready loads nothing during a test, so the numbers stay clean.

**Recommended models**
- **"👍 Recommended · ⓘ why these"** is now the first line of every model menu.
- **✦ Update with the Tiiny's AI** no longer breaks off after minutes of thinking: the answer is streamed, asked once more if the connection drops, and keeps going in the background. The log notes when it starts.
- Helpers ranked by: fits beside the main model, then speed (no thinking first); Qwen3-4B-Instruct first.
- The table shows each model's NPU share once, and its Close bar is slimmer.

**Faster**
- A project's search scores each piece once instead of at every comparison: noticeably quicker with many files.

## What's new in 4.5.0 (with NAS agent 1.7.0)
Everything from the 4.4.1–4.4.12 test builds, plus another review (programmer, white-hat, attacker) of all of it, fonts and pictograms included.

**Recommended models**
- **👍 in every model menu:** the recommended model for that task, with a few words why; one that isn't on the Tiiny is offered first, to download right there (asked once, with the size and the free space).
- **Models → 👍:** the whole set as a table, one row per task, ✓ on your Tiiny or ⇓ to download; Download all missing.
- **✦ Update with the Tiiny's AI:** the most capable chat model on your Tiiny reads the Store's list and decides anew, in the background, nothing from outside; Back to the built-in set undoes it.
- Settings → Display → Recommended models: shown or hidden.

**Chat**
- **Projects** (🕘 → ＋ New project): a name, files (up to 50) and chats; each question gets the matching pieces of the files, by meaning with the Tiiny's embedding model and reranker, else by words. The files stay on the phone; deleting removes only the project's copies.
- **Several files per message** (up to five), each with its own ✕.

**Create**
- **Quick edits** (Image → Edit): Extend the picture, Remove an object, Remove the background, Zoom into a part, each with the FLUX.2-klein model made for it; a missing one downloads on the spot.
- **Improve prompt** uses Qwen-Image's own prompt enhancer (PE-T2I, PE-I2I) when it's there; with Qwen-Image chosen and none yet, ✦ offers to download it.
- **Voice:** dialogues with up to 4 voices (VibeVoice-1.5B); changing a recording's voice (CosyVoice; how the Tiiny wants it is still unconfirmed, the log shows its answer).
- **Transcribe:** who said what, with times (MOSS-Transcribe-Diarize).

**Models**
- **Store search** by name, maker, type or ability ("tts", "ocr", "0.6B"), no longer by words buried in descriptions.
- The Store's list goes into the log once per start (and when it changes).
- **Always ready** also keeps the embedding model, the reranker and a voice for reading aloud loaded.

**Fixes**
- **Choosing images and files works again** everywhere (since the app lock, every picker failed or closed the app).
- If the app ever crashes, the reason is in the log at the next start.

## What's new in 4.4.0 (with NAS agent 1.7.0)
Everything from the 4.3.1–4.3.13 test builds, tested on the phone, plus a full review (programmer, white-hat, attacker) of the app, the NAS agent and the link between them, with every font and pictogram checked.

**Look (Settings → Display)**
- **Style:** colours from your wallpaper (the standard) or a designed look: A · Ink & Paper, B · Graphite & Brass, C · Alpine Slate, each light and dark.
- **Pictograms:** colourful emoji, line icons in colour, or line icons in the style's colour. With line icons, every pictogram in the app is one thin-line family: the bin, share, back, history, microphone, the buttons' signs (⟳, ✎, ⇓, ⏸, ■…), the bottom bar.
- **Typefaces:** Phone's font, Designed pair (titles in the style's face, text in Inter), or Inter everywhere.
- **One size scale everywhere**, five levels: page titles, section headings, card titles, body text, notes and captions. Every text sits on one of them.
- **Status bar:** standard or quiet (one thin line).

**Privacy and backup (Settings)**
- **App lock:** fingerprint, face or the screen lock, at once or after 1, 5 or 15 minutes away. With it on, the recent-apps view shows no picture of the app.
- **Backup to the NAS:** everything of the app's, encrypted on the phone with your backup password (Show / Hide while typing); the NAS can't read it; the newest five kept; ⟳ reloads the list. Restore checks the whole backup first (a cut-off one is refused), then puts it in place as the app closes.
- **Encrypted link to the NAS agent:** the app pins the agent's own certificate the first time; Test shows its fingerprint, and the agent's log shows the same. If an agent that offers encryption answers without it, Test says so and tries encrypted again.
- **Find on my Wi-Fi** never sends your API key to an unknown device: a device that wants a key is only offered as "maybe the Tiiny".

**Easier**
- **Start page:** tasks instead of models. Cards in a row line up; **long-press a card and drag it** anywhere ("Original order" undoes it).
- **Undo instead of "Are you sure?"** in the Gallery, the full view and the chat list; it stays above the keyboard.
- **From outside the app:** the icon's long-press menu, a home-screen widget, Quick Settings tiles "Ask Tiiny" and "Translate copied".
- **Copies on the Tiiny (🗃)** in Chat, Create and the Gallery, just left of ⟳: the texts the Tiiny keeps, by day, to delete.
- **Settings grouped:** everything about the Tiiny together (🔎 left of the address).

**Models**
- **Updates work:** each card's Update and ⟳ Update models (all waiting updates in one list) start the Tiiny's update; the card shows "Updating X%". The Tiiny removes the old copy when an update begins, so ✕ on an update offers Pause; stopping leaves no copy.
- While an image is being made: ✕ and a Preview switch at the top right of the progress card.

**NAS agent 1.7.0:** the encrypted link and the backups; an email with an odd date or a calendar entry with an odd time no longer stops the whole summary; cut-off backup uploads are cleaned up; the log shows the certificate's fingerprint. Update it on the NAS: `cd ~/tiiny-agent && sudo docker compose pull && sudo docker compose up -d`.

Help (?) on every page and the welcome tour cover all of it.

## What's new in 4.3.0 (with NAS agent 1.6.0)
Everything from the 4.2.1–4.2.4 test builds, tested on the phone, plus another review (programmer, white-hat, attacker) of the changes and of updates, page reading, sharing, notifications and unlocking.
- **Full screens fit the screen:** the full view, the 3D viewer and Code's preview no longer run off the bottom.
- **Full view of a 3D model:** 🧊 View in 3D at the top beside Share; tapping the picture opens the viewer too.
- **No USB promises:** the Tiiny's USB link is made for computers (tested: the phone gets no connection on the "To PC" port), so the texts no longer mention it. Wi-Fi at home, WireGuard away.
- NAS agent: unchanged at 1.6.0.

## What's new in 4.2.0 (with NAS agent 1.6.0)
Everything from the 4.1.1–4.1.23 test builds, tested on the phone, plus a full review (as programmer, white-hat and attacker) of the app and the NAS agent.

**Gallery and results**
- **Swipe** left or right in the full view to the next or previous result, in the Gallery's order (a result with several images turns its pages first).
- **Tiles** for images, **videos (🎬, a frame from the clip)** and **3D models (🧊)**; texts and sound stay cards.
- **3D models open in the app:** its own viewer (turn with a finger, pinch to zoom; nothing is loaded from the internet). "Other app" still hands the file on. The tile shows the model itself once viewed.
- Several at once: long-press to mark, then share or delete; delete always asks first.
- Send to chat from a result; descriptions and OCR text show formatted.

**Pictograms**
- One set across the app: the help (?), hints and the legend now show exactly the pictograms on the buttons (history, save, microphone, share, delete…), and each page's help starts with its sidebar pictogram.
- 👂 for speech-to-text (ASR) everywhere; a drawn OCR pictogram for reading text from images.
- Models → Types: pictogram and name for every type, whatever the Labels setting.
- Settings → Labels → ⓘ lists every pictogram, the model types included.

**Models**
- **🧭 Help me choose** (top right): Chat opens with "Which model … fits best for this:"; the chat model looks through your Tiiny and the Store (new tool find_models) and suggests one or two.
- Making room on the NPU: the app picks what to unload itself (the smallest loaded model that frees enough, otherwise the fewest), named in one question.

**Chat**
- Chats (history) open as a small window: rename and delete (tap the red bin twice) react reliably.
- Cut-off answers say so ("go on" gets the rest); long files are condensed only when really long.
- Images from the Gallery; a warning when the model can't see images.

**Create**
- Characters (same person in every image), live preview ("Step 12 of 40"), Song → Separate tracks (vocals and backing), "From your audio" as a voice clip or style reference, Loop → Key back on screen.

**Code**
- ⋮ (project actions) and ▶ Preview right after the project; the preview fills the screen, isn't cut off, and can't show any file of the phone's outside the project.
- Enter sends, as in Chat.

**Status bar and Settings**
- Save no longer flashes the status bar red: it stays green unless the Tiiny's address or key changed; while checking it's amber ("One moment…").

**Automate and NAS agent 1.6.0**
- ntfy pushes in plain text, a test push from the app (🔌), a topic check, and a note in the agent's log for each push.
- The agent retries when the Tiiny is busy (HTTP 502/503/504, code 150004, recognised as the app does).
- Safer: a web page whose name switches to a home-network address after the check (DNS rebinding) is refused; calendar links must be web addresses (never a file on the NAS); connections that send nothing are dropped after 30 s.
- **Update the agent** to get 1.6.0: on the NAS (SSH), `cd ~/tiiny-agent && sudo docker compose pull && sudo docker compose up -d` (also in Set up NAS, step 5).

**Under the hood**
- File names from the Tiiny are cleaned before saving; a 3D model's picture is size-checked; deprecated icons replaced.

## What's new in 4.1.0
Everything from the 4.0.7–4.0.24 test builds, tested on the phone, plus a final review.

**Gallery and results**
- Delete an image in the full view (asks first). Long-press to mark several, tap more, then Share or Delete them together; Back leaves marking.
- **Send to chat** from a result or the full view: the image or text arrives in the chat as an attachment. Images also have **Edit**. In the full view both sit at the top; a faint magnifier in the corner hints at zooming.

**Chat**
- ＋ → **Image from the Gallery**. An image for a model that can't see images is pointed out, and Send waits for a model with 👁.
- **Copies kept on the Tiiny** (🕘 menu): the Tiiny keeps a copy of every chat from every app, even incognito ones, by day. Delete today's or all, after a warning (whole days, can't be undone).
- **Enter sends** also through keyboard apps that turn a hardware Enter into a line break.
- **Faster follow-up answers:** the thinking depth goes with the question, so the Tiiny's prompt cache keeps working.

**Create**
- **Image → Characters:** describe someone once; tick them and they look the same in every image (same words and seed).
- **Image → Advanced → Live preview** (off by default): watch the image form, every 4 steps; makes images slower.
- **Songs with SongGeneration are complete** over Wi-Fi/WireGuard: exactly the chosen length, separate vocal and backing tracks as extra files (before, shorter songs were the cut-off opening of a long one).
- **Style chips** show ✓ when their word is in the text; tapping again takes it out.
- **Transcribe** reads WAV at any rate, stereo or 24/32-bit, and FLAC, Ogg and Opus.

**Automate and NAS agent 1.5.3** (update on the NAS: `cd ~/tiiny-agent && sudo docker compose pull && sudo docker compose up -d`)
- NAS runs show "Running on the NAS…" and their result appears by itself; ↻ fetches NAS results.
- News: when SearXNG finds little, the week's news, then Google News (and on the phone Bing News).
- webcal:// calendar links work; wrong links and ntfy addresses are pointed out; connector answers go away when you change a field.
- Agent tools alphabetical and named as in the editor.

**Everywhere**
- **Busy Tiiny:** "busy" answers (150004, "xh2a backend fail" after a load, 502 while another model loads) are tried again after 5, 10 and 20 s instead of failing.
- **Tables** with long texts show one block per row; <https://…> links lose their brackets.
- Shorter explanations in Settings, Chat and Create; the ? help covers the new things.

## Earlier in 4.0
4.0.6: NAS agent 1.5.0 (both apps on one NAS), Automate's Back, delete asks first, usual image shapes, tables, light-mode status bar. 4.0.5: several calendars for the NAS (agent 1.3), set-up guides for NAS, iCal and ntfy. 4.0.4: NAS agent 1.2 (the Tiiny reachable from the NAS), test answers under their button with a link to the log, lost-token step. 4.0.3: NAS agent 1.1 with your phone's time zone, one automation at a time. 4.0.2: voice via the model's own port, long recordings, song style references, safer attachments, Mode (Auto/Dark/Light), new pictograms. 4.0.1: the NAS agent's terminal guide. 4.0.0: Code, Automate, Translate, the redesigned Create and Gallery, chat attachments and dictation, incognito, NPU care, Speed statistics, guides. Details in those releases.

## The NAS agent, version by version, 2.9.5 to 2.10.2
Until 5.9.4 these notes stood in the agent's own README; the newer versions are in the notes above.

What 2.10.2 changed (with app 5.9.4): the calendar knows monthly and yearly repeats (every second month on the 15th, the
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
