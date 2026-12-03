# The demo's patterns

Each situation in the demo app has one pattern, and this document names it (D228). Sizes, colours, type and the look of
each part are in [demo-app.md](demo-app.md), section 8. Where the two disagree about which pattern to use, this one is
right.

**No pattern fits, or two could:** stop, and propose one to the owner, with a picture in light and dark. Once approved
it goes here and into the design system (with its sample, its screenshots and, for a part with one use, its entry in the
lint rule), and only then into a screen. A screen never has a look of its own, and nobody chooses between two patterns.

## Layout

1. **Page.** A top bar, at most one introduction (`PageIntro`), sections, then at most one main button in the bar at the
   bottom (`PageActionBar`).
2. **Section.** Its name starts where its rows' text does. There is 8 dp under it and 24 dp between sections. Notes go
   under the list, on the same edge (`Section`, `SectionLabel`, `SectionNote`).
3. **Corners.** A list, the pick's card, a pop-up and every other card have 12 dp corners. Sheets, bubbles and the
   message bar have their own.
4. **Lists.** One card with dividers, everywhere: `GroupedList`, or `GroupRow` for each row of a lazy list. A divider
   starts where its rows' text does (`DividerInset`). In one list every row has something before its text, or none has.
   Chats, messages, the drawer's links and the two layout pictures are not card lists.
5. **Height.** What is at either end of a row is centred on up to two lines of text, and is on the first line of more.
   Two exceptions: a model's row has its fit symbol on its name's first line (D251), and the card's table of sizes keeps
   its three columns on one line, with "On phone" or the size's title ("Smaller", "Recommended", "Best quality") under
   the quant (D252), and in large text its radio mark is centred beside all its lines. A row whose text changes as the
   person watches (a download, a document being added) has room for two lines under its name from the start, and what
   is beside them never moves (D229).
6. **Fixed places.** A new part has one layout, which never depends on whether its text fits. A message's time is on its
   sender's side: the end of the person's, and the start of a reply's. A voice message's length and time are always
   under its sound. In large text, text wraps, buttons side by side stack with the main one first, and a message's link
   goes under its words.

## Rows

7. **Kinds.** A row opens a page (chevron), does something, starts a deletion (red), is a switch, shows a value, copies
   one, opens in place (down arrow), sets a number (slider, tap to type), is a choice, is a thing (a model, a download, a
   document), or asks a question in its own place. There are no others.
8. **Things.** One with a page, a sheet or a card of its own there opens it from its whole row. A row on Downloads has
   none. Other actions are at the row's end.

## Choosing

9. **Short names.** Two to four that fit: one bar (`SegmentedButton`). More, or too long to fit: chips (`ChoiceChips`).
10. **Names that need explaining, and things from a list.** Radio marks before the text (`ChoiceList`, `ChoiceRow`, and
    `ModelRow` and `QuantRow` as choices), with no outline on the chosen one. Choosing a model is this in the chat, in
    Settings and on the Server page. So is choosing its size.
11. **Others.** On or off: a switch. A number: a slider that can be typed into, except on Glass, whose sliders show
    percentages. A range: two number fields. A picture: only the two layouts, whose chosen one has an outline.

## Buttons and links

12. **Main button.** At most one on a page or sheet: filled, full width, at the bottom. When it can't be used, the
    reason is above it, unless the page makes it plain (an empty field). The only other one is the pick's small button,
    in its card.
13. **Other actions.** An underlined link at the end of a row or a line, or under text, starting where the text does
    (`LinkUnder`). Those under a model card's main button are centred (rule 29). No button is outlined.
14. **Icon buttons.** In top bars, search fields, the message bar, replies, code and row ends, each with a name for a
    screen reader. The one floating button is New chat, in Chat list.
15. **Reset.** A value's is in its row, and a section's is beside its name (always there on Glass, off at the defaults).
    A whole page's or sheet's is a link at its end: "Reset to the model's defaults" for a model's values, else "Reset to
    defaults". A sheet's is always there, and off when there is nothing to reset, so that nothing moves. The line that
    names a search's filters has its own "Reset".

## Removing, and asking first

16. **Words.** "Remove" for what can be had or added again, "Delete" for what can't, and "Cancel download" for one under
    way. As actions the words are red. A bin or a ✕ alone isn't, as it isn't the answer.
17. **Where.** What has a card of its own with actions (a model) is removed there, and a swipe is a shortcut to the same
    question. Anything else has a bin at its row's end (`RowDeleteAction`).
18. **Questions.** Asked in the row, card or foot they are about (`AskInPlace`), and gone when what they are about is. A
    pop-up (`DemoDialog`) only explains, or asks what no row can: pairing a computer, or leaving the model being served.
19. **Answers.** "Cancel" as a link and one filled button, red when it removes or deletes something. Back is Cancel.

## Empty, loading, failed

20. **Empty.** A page says what it is for (`PageIntro`) over its main button. A page that still has a section keeps it.
    An empty section or search is one grey line (`Notice`) with a link if there is something to do, and never a card. An
    empty chat has its greeting.
21. **Loading.** A thin line for a page, a search or a model, and a ring for an item. Nothing flashes for a quick load.
    Words only where it isn't clear without them ("Reading page 3 of 12").
22. **Failed.** What the person did: what failed in red, then why in grey, and ✕. If it can be tried again (starting the
    server), "Try again" is in place of ✕ until it works; any other way forward is a link under it, and the reason
    doesn't repeat what the links say. What didn't load: grey, with "Try again". A wrong value: red under its field,
    which keeps it. An item: in its row, "Stopped" or "Couldn't add." in red, then why.
23. **A download** is the same on every screen, BGE Small's too (`DownloadRow`): its ring pauses, resumes or tries
    again, and its ✕ cancels or removes it. Cancelling asks only once enough has arrived: "Gemma 3 4B: 0.9 of 3.4 GB has
    arrived. Cancelling deletes it." A stopped one always asks "Remove this download?", over "Gemma 3 4B: the part that
    has arrived will be deleted." or "Gemma 3 4B: nothing has arrived yet." The strip on Models has no controls.
24. **In a chat and in voice mode.** One line in a card over the message bar or the microphone (`LimitLine`), with at
    most two links. A download the line's link started is shown in the same card, under the line, as rule 23's row
    until it is done (D244). It has ✕ too when the person can act on it or just close it. "Editing your message" with "Cancel"
    uses the same card. A failed reply's line is under the reply.
25. **Closing and retrying.** ✕ closes every message (`Notice.onClose`, `CloseAction`, `Limit.note`). One that something
    waits on has no ✕. Nor does one about how things are now ("No Wi-Fi address found…"): it goes when they change. "Got
    it" is only a pop-up's that explains. Retrying is always "Try again". Nothing says that something worked: the screen
    shows it.

## Sheets

There are five kinds, all with the same title. The general `DemoSheet` is the design system's own.

26. **Menu** (`MenuSheet`). Things to do, and switches, each with an icon: adding to a message, a chat's options, a
    message ("Message" or "Reply"). Renaming happens in its menu.
27. **Choice** (`ChoiceSheet`). Choosing one closes it: thinking, and a chat's model, whose sheet has other lists that
    belong to the choice.
28. **Options** (`OptionsSheet`). They apply at once, and the reset is at the end: the search's filters, and a chat's
    own values.
29. **Details** (`DetailsSheet`). Facts. A model's card (`ModelDetailsSheet`) adds its main button, with centred links
    under it, and is the one sheet that takes a layout, as it holds a model's page; only `ModelSheet.kt` may use it.
    **Reading** (`ReadingSheet`) is text only: documents, sources and licences.

## Parts with one use

30. These stay where they are: messages, thinking, Markdown and code, the message bar and recording, a message's
    documents and photos, the jump button, the starters, Models' searches in two lines (`ChipRows`, D250), day and switch lines, the photo
    viewer, voice mode, the docked view, the share picture, the drawer, the tabs, chat rows, the layout pictures, the
    glass preview and what scrolls under it, the fit symbols and their key, the two download strips and the server's
    code. The rules above still hold for the ordinary rows, buttons and messages beside them.

## Not in the app

31. What to use when one of these is needed. "Ask" means that there is no pattern: propose one first.

| Situation | Use |
|---|---|
| Drop-down or context menu | A menu or choice sheet |
| Toast, snackbar, a message that something worked, undo | None: show the result, and ask before removing |
| Tooltip | None: the label says it, or a note under the list |
| Banner across a page | A message at the top of the page (rule 22) |
| Full-page spinner, placeholder shapes | None (rule 21) |
| A whole page failed | One grey line with "Try again" (rule 22) |
| Offline | A grey line where it matters, never over the whole app |
| A permission | Android's own question when the feature is used; if refused, a message with one link |
| Choosing a file, photo, date or time; sharing | Android's own |
| A form with several fields | Sections, problems under the fields, Save at the bottom (rules 2, 12 and 22) |
| Leaving with unsaved changes | Ask |
| Choosing several | A switch for each of a few; more: ask |
| A password or key | The hidden field (`SecretField`) |
| A table | Value rows for facts; any other: ask |
| Tabs in a page | One bar for two to four views, chips for more |
| Steps, or a tour | Ask; a first run is the Models page |
| Reordering, dragging and dropping, pulling to refresh | Ask |
| Charts, maps, video, advertising | Ask |
| A badge or count | Words at the row's end; a dot on an icon only for what needs the person, or for the server while it runs (D247) |
| A home-screen widget, or a new kind of notification | Ask; today's notifications are Android's layout with the app's words |
| A layout for tablets, unfolded phones or landscape | Ask |
| Anything else | Ask |

## How it is kept

- **Types.** The sheets take what they show, and the general sheet, card, question and radio mark are internal to the
  design system.
- **Lint** (`DemoOwnDesign` in `demo/lint`). An error when a screen draws a surface, takes a gesture, or opens a window
  or a toast itself, by a call or a reference, and when a part with one use is used in any file but its own, which is
  known by its package and name. A main button is one of those parts, so a page's is its `PageActionBar`.
- **The gallery.** `SampleGroups` is the one list of what the debug gallery shows and what the screenshots record: each
  group in light and dark, at normal and at large text. Voice mode has a screenshot of each state instead.
  `GalleryCoverageTest` follows what the gallery calls, and fails when that never reaches a public part.
- **Design reviews.** Lint can't tell whether a pattern suits its situation, so each review checks the changed screens
  against this document.
