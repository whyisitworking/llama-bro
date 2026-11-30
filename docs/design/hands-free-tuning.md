# Voice mode's microphone: tuning on the phone

Status: hand-over note, 2026-11-24, for the owner. Round 1 run (fine), 2026-11-27; round 2 is D191's acceptance
check, not yet run.

The decisions are D147 and D191 in [../decisions.md](../decisions.md#d191); the voice view is
[demo-app.md](demo-app.md) §4.8. The numbers are first guesses taken from upstream's dictation detectors (D140), and
the host tests only check that the rules hold, not that they feel right.

## What to set up

- A debug build of the demo on the phone, LFM3-Omni-2B loaded (the model that talks), captions on as usual.
- No settings to change: the microphone is on when voice mode opens, and talking over a reply interrupts it (D191).
- About ten minutes, attended; no model inference beyond a handful of short turns (D100's "short and attended").

## Round 1: hands-free turns

Try each, with the phone on the table at arm's length, then held close:

1. A short answer ("Yes.", "Hello.") in a quiet room. It should be sent about a second after you stop.
2. Two sentences with a natural breath between them. The breath must not send the first sentence on its own.
3. A sentence with a thinking pause in it ("I'd like a story about... a lighthouse."). Note how long a pause you can
   make before it sends: about 0.9 s is the design.
4. Silence for half a minute with a fan, a TV at low volume or street noise. Nothing should be sent, and the logo's
   level may move but the voice view should stay on "Listening".
5. The same noise, then talk over it. The turn should start and end as in a quiet room.
6. Answer the instant the reply ends ("Yes." right on its last word). The turn should start and keep the "Y": the new
   listener starts from the room's floor the last one heard, so its first block of speech counts.
7. Cough, knock or clap a few times with nothing said: no turn is sent. After three of those in a row, or two minutes
   of nothing, the mic turns off, and the state line says "Muted: too noisy to hear you" or "Muted: nothing said for 2
   minutes" (the status bar's mic dot goes).
8. Press Home and come back: it listens again if the mic was on; muted stays muted.

Listen for (in the saved voice bubbles, which replay what was sent):

- The first syllable cut off: the start is late or too little is kept before it.
- A turn that ends inside a sentence: the end pause is too short, or the room is so loud that quiet never comes.
- A turn that waits too long after you stop: the end pause is too long.
- Turns sent on noise alone, or the logo jumping on a door, a cough or a keyboard: the start is too easy.
- Quiet speakers or a far phone never starting a turn: the start is too hard.

## Round 2: talking over a reply (always on with the mic on)

Ask for something long ("Tell me a story.") and, with the mic on:

0. Where the reply plays. Replies play as a call's voice in every session now, so the phone's echo canceller has them as
   its reference; on Android 12 and later voice mode moves the call's voice to the loudspeaker when no headset is in.
   Check that the reply comes from the loudspeaker (not the earpiece) at a normal volume, that the volume keys change
   it (they now move the call volume), and that with headphones it plays in them, also when they are plugged in or
   out mid-reply. The phone is in communication mode while voice mode is open: listen for any audible side effect (a
   click, a drop in volume, other apps' sound changing) as voice mode opens and closes, and check that the previous mode
   is back after closing it, leaving the screen, and after an error. On Android 10 and 11 replies play as the
   assistant's, and only the app's own echo guard keeps the reply from stopping itself.
1. Five long replies on the loudspeaker at about 70% volume, the phone at arm's length on a table, saying nothing (and
   nothing in the first second either: speech during the warm-up teaches the guard a louder echo, and that reply may
   then not be interruptible). **Pass: none stops itself.** If one does, the echo is getting through: raise the margin
   or the warm-up below.
2. Talk over a reply at a normal voice, five times. **Pass: 4 of 5 stop within about half a second** and take your turn.
3. The same with wired and Bluetooth headphones: it never stops itself, and stops at once for you.
4. Turn the volume up in the middle of a reply (the known weak spot: the guard learnt the echo at the old volume). A
   note, not a pass or fail.
5. Mute during a reply: it plays on. Unmute: after about a second, talking stops it.
6. Mute in the middle of a sentence: what you said so far is sent (F194). Mute before speaking: nothing is sent.
7. Tap the llama while it thinks and while it speaks: each stops the reply.
8. TalkBack on: open voice mode and wait 30 s silent. No turn is sent from TalkBack's own announcements ("Listening",
   "Muted").
9. Another app or a call taking the microphone: "Not listening", the mic off.
10. The status bar's mic dot is off whenever the toggle is off.

If 1 fails: raise `ECHO_MARGIN_DB` by 3 dB steps (to 16) and `ECHO_WARM_UP_MS` to 900, one at a time; still failing,
the route-aware fallback (no interruption on the bare loudspeaker, said in the hint), recorded as an F and an
amendment of D191. A phone call or another app taking the audio should end the listening, as before; the reply
starting must not (the microphone and the speaker share one focus, for the whole session).

Listen for a reply that stops on its first words (the warm-up is too short), one you have to shout over (the margin is
too high), and a turn that starts with the reply's own last words in it (the echo got into the kept audio: only the
interrupting speech and 0.1 s before it are kept).

Known limits. Until the `EchoGuard` has heard `ECHO_WARM_UP_MS` of the reply's audible playback, speech cannot interrupt
it, and an interruption keeps only the `ONSET_BLOCKS` of sound before its start. A reply without audio gives the guard nothing to
learn from, so voice cannot interrupt it; tapping the llama stops it.

Result, 2026-11-28, one phone on its loudspeaker: items 1, 2 and 6 passed, as did a short sound just before a reply
(the reply plays) and the light theme's llama. Not yet run: headphones (3), the volume change (4), TalkBack (8) and
another app taking the microphone (9).

## Round 3: the message bar's mic (D192, D193)

On a model that hears, with the bar empty. Not yet run.

1. Tap the mic and say a sentence: the words land about a second and a half after you stop. Two sentences with a breath
   between them, and one with a pause to think: note how long a pause ends it. Tap and say nothing: it ends after ten
   seconds with nothing written. Then dictate in a noisy room: if no pause is heard, ✓ ends it.
2. Hold the mic: one buzz, as the recording shows. Say something at once and let go: it is sent. Play it back: is the
   first syllable there? Let go after a silent second: nothing is sent, and the line says so. Whisper, and speak quietly
   in a loud room: note whether the message is dropped. In a steady noise (a fan), a silent hold must send nothing. If
   one is sent, the microphone's first blocks may be quieter than the room: log their levels before changing the meter.
3. Hold and slide to the lock, then lift on its near edge, its middle and its far edge: it locks each time and never
   sends. How much of it does the thumb hide? Lift just short of it: it is sent. Hold and talk for half a minute: the
   finger's drift must not lock or cancel. Slide to cancel. Start the hold on the mic's outer edge and slide to the
   start: no back gesture starts. Note whether 120 dp and 80 dp feel right, whether the buzzes of the hold, the lock and
   the cancel can be told apart, and whether the mic going back to its slot at once looks abrupt. With a second finger,
   tap "Slide to cancel". Look at the lock's glass over a chat, light and dark, and in landscape, at the largest font
   and display size, with photos in the bar, with a line above the bar, and on a tablet or in split screen.
4. In the Sidebar layout, drag from the mic toward the end before the buzz: the drawer opens and nothing is recorded.
   After the buzz, slide both ways: the drawer stays shut. Try both in a right-to-left language.
5. With the keyboard up and the bar empty, hold: the keyboard and the bar stay where they are. Slide to the lock: it
   locks, and the keyboard closes. Cancel, and let go to send: the keyboard is still up after each. Also in landscape,
   where the keyboard may fill the screen. Typing with another finger while holding writes nothing.
6. Hold, then one at a time turn the phone, go home, lock the screen and take a call. The first three stop the
   recording, which waits for ✕ or ↑. When a call takes the microphone and the finger stays down, the mic turns into ↑
   and lifting sends. Hold past two minutes without looking: note whether a buzz at the end is missed.
7. With the microphone not allowed, hold: Android asks, with no buzz. Allow it: nothing records, and "Hold the mic for
   a voice message" shows. Reset the permission and tap: after it is allowed, dictation starts. Refuse it, allow it in
   Android's settings and tap: the line about it goes.
8. With TalkBack: "Dictate"; double tap and hold, and the actions menu's "Record a voice message". Check whether a
   double tap and hold locks the recording or makes it a held one, which is sent when the finger lifts. Check that
   "Recording", "Recording, hands-free", "Recording discarded", "Writing it down" and "Nothing was heard, so nothing was
   sent." are spoken, and where the focus goes when ↑ takes the mic's place. With no permission yet, the record action
   records once it is allowed.

## What to change

In `demo/app/src/main/kotlin/com/suhel/llamabro/demo/audio/Pauses.kt` (`TurnDetector`, `EchoGuard`) and
`demo/app/src/main/kotlin/com/suhel/llamabro/demo/voice/HandsFreeEar.kt` (`HandsFreeEar`), in their companions:

| Constant | Now | Raise it when | Lower it when |
|---|---|---|---|
| `TurnDetector.START_SPEECH_MS` | 250 ms | noise bursts start turns | short words ("Yes.") are missed |
| `TurnDetector.END_PAUSE_MS` | 900 ms | turns end inside sentences | it waits too long after you stop |
| `TurnDetector.MAX_TURN_MS` | 60 s (90 s hard cut) | long monologues are cut | (rarely) |
| `TurnDetector.INTERRUPT_SPEECH_MS` | 400 ms | a word of echo interrupts | interrupting feels slow |
| `EchoGuard.ECHO_MARGIN_DB` | 10 dB over the echo | the reply stops itself on the speaker | you must shout to interrupt |
| `EchoGuard.ECHO_WARM_UP_MS` | 600 ms of audible playback | the reply stops on its first words | early interrupts are missed |
| `EchoGuard.ECHO_TAIL_MS` | 300 ms | the reply stops itself just after a loud word | interrupting in its pauses is missed |
| `EchoGuard.MAX_COUPLING_DB` | 0 dB | (only with no echo cancellation at all) | talking during the warm-up blocks interrupts |
| `Spoken.MIN_SPEECH_MS` | 300 ms (also a released voice message's, D192, and a dictation's, D193) | coughs and knocks are sent as turns | short answers are dropped as noise |
| `DictationEnd.END_PAUSE_MS` | 1.5 s | dictation ends while you think | it waits too long after you stop |
| `DictationEnd.IDLE_MS` | 10 s | it gives up before you start | it listens too long to nothing |
| `DemoSize.slideToCancel` | 120 dp | recordings are cancelled by accident | cancelling is a stretch |
| `DemoSize.slideToLock` (it moves the lock too) | 80 dp | recordings are locked by accident | locking is a stretch |
| `HandsFreeEar.MAX_DISCARDS` | 3 in a row | it gives up in a room that is only briefly noisy | it keeps listening to noise too long |
| `HandsFreeEar.IDLE_MS` | 2 min | it stops listening while you think | the microphone stays on too long unused |
| `HandsFreeEar.BEFORE_MILLIS` | 700 ms | first syllables are cut | the kept audio carries noise |
| `HandsFreeEar.ONSET_BLOCKS` | 2 blocks (0.1 s) | an interruption's first syllable is cut | it carries the reply's last word |
| `SpeechDetector.ABOVE_FLOOR_DB` | 9 dB | noise starts turns (this also moves dictation's pieces) | quiet speakers are missed |

`BEFORE_MILLIS` also bounds what an interruption keeps: it is cut to the interrupting speech plus `ONSET_BLOCKS`, but
never more than `BEFORE_MILLIS`, so raising `INTERRUPT_SPEECH_MS` past it cuts the interruption's first words.

Change one at a time, by a step of about a third (for example 900 to 1,200 ms), and keep the host tests passing
(`PausesTest`, `VoiceConversationTest`, `MicVoiceTest`); a measured change is worth a finding (`F<n>`) cited next to the constant.
`SpeechDetector.ABOVE_FLOOR_DB` is upstream's number and dictation's too, so prefer the turn constants first.
