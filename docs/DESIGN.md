# Nexus AI design

Nexus AI follows the [Taste Skill](https://github.com/Leonxlnx/taste-skill) (design-taste-frontend,
v2.6) and borrows a few calm-UI rules from [Rakazo](https://github.com/elie222/rakazo). This file
records the chosen system and how to apply it.

## Chosen system

The Taste Skill dealer script picked the direction:

```sh
node .agents/skills/taste-skill/scripts/style.mjs software "on-device AI chat app"
# page kind: software · trade: on-device AI chat app
# draw: terrain, specimen, spectrum, peek, feature
```

- Page: **software** (marketing kind, used here as the product voice: one clear offer, plain facts)
- Trade: **on-device AI chat app**
- Palette: **white-mint-tiles** (white ground, grey tiles, mint accent fields, ink text)
- Type: **funnel** (Funnel Display for headings, Funnel Sans for body, DM Mono for code and labels)
- Radius: **soft** (10 / 14 / 20 / 28 dp)
- Violet is forbidden. No hue appears except mint, status red in a delete confirmation, and the
  ink/grey scale.

## Color tokens

| Token | Light | Dark | Use |
| --- | --- | --- | --- |
| `background` | `#FFFFFF` | `#0F0F0F` (soot) | Page ground |
| `surface` | `#F3F3F3` | `#1A1A1A` | Tiles, cards, inputs, composer, quiet fills |
| `raised` | `#FFFFFF` | `#161616` | Buttons and notices that sit on a surface tile |
| `ink` | `#232323` | `#F4F4F0` | Primary text, icons, slider thumb |
| `muted` | `#686868` | `#9B9B9B` | Secondary text, mono metadata, inactive nav |
| `accent` | `#A1FFCB` (mint) | `#D4FF9C` (pale lime) | User bubbles, active nav pill, progress fill, cursor, tags, slider track |
| `onAccent` | `#232323` | `#161616` | Text and icons on the accent |
| `action` | `#232323` | `#D4FF9C` | Primary button fill, send button |
| `onAction` | `#FFFFFF` | `#161616` | Text and icons on the primary action |
| `outline` | `#E4E4E4` | `#2B2B2B` | Hairline dividers and 1dp borders |
| `danger` | `#B3261E` | `#FF7A70` | Destructive confirm button and error dot only |
| `codeBackground` | `#F3F3F3` | `#171717` | Code panel and inline code background |

Dark mode follows the system (`isSystemInDarkTheme`). Status bar and navigation bar icons switch
with the theme in `MainActivity` (`isAppearanceLightStatusBars` / `isAppearanceLightNavigationBars`).

## Typography

Fonts are bundled static TTF files in `app/src/main/res/font` (no downloadable fonts):

| Role | File | Source |
| --- | --- | --- |
| Headings (semibold, bold) | `funnel_display_semibold.ttf`, `funnel_display_bold.ttf` | Funnel Display, Fontsource |
| Body (regular, medium, semibold) | `funnel_sans_regular.ttf`, `funnel_sans_medium.ttf`, `funnel_sans_semibold.ttf` | Funnel Sans, Fontsource |
| Code and mono labels (regular, medium) | `dm_mono_regular.ttf`, `dm_mono_medium.ttf` | DM Mono, Fontsource |

- Every heading (display, headline, title) uses Funnel Display with **-0.03em** tracking
  (-0.02em for title sizes).
- Body text uses Funnel Sans, 16sp / 25sp for chat, 14sp / 21sp for dense text.
- Mono metadata labels use DM Mono Medium, 11sp, 0.07em tracking.
- Code and numbers in code style use DM Mono Regular, 13sp / 20sp.

## Shape and spacing

- Gutter: **20dp** on every screen edge. Top bars are 64dp tall with a hairline below.
- Radius scale: 10dp (quiet buttons, copy actions), 14dp (buttons, inputs, chips, code panels,
  notices), 20dp (cards, user bubble), 28dp (dialogs, onboarding preview, provider dialog).
- Dividers are 1dp hairlines in `outline`. No shadows. Separation comes from flat surface tiles
  and hairlines.
- User messages: mint block with ink text, rounded 20/20/20/6 (bottom-end corner is sharper).
- Assistant replies: no bubble. A mono `NEXUS` label row with a copy action sits above the
  rendered markdown.
- Code blocks: mono panel with a hairline border, a lowercase language label, and a `COPY`
  action that turns into `COPIED` for 1.6 s.
- Streaming replies end with a blinking soft mint block cursor (520 ms alpha tween).
- Wordmark: "Nexus" in Funnel Display Bold plus "AI" set in a mint block with ink text. It
  appears on the splash, onboarding welcome, chat empty state, history empty state and About.

## Components

- **Buttons.** One primary action per view: 52dp tall, 14dp radius, `action` fill.
  Secondary buttons are `raised` with a 1dp hairline. Quiet buttons are text only. Inline
  confirm buttons in dialogs follow the same shapes. Mobile cards use full-width primary buttons.
- **Inputs.** `NexusTextField`: surface fill, 14dp radius, 1dp hairline border, 14/13dp padding,
  ink cursor. The API key field uses `PasswordVisualTransformation` and a masked preview line
  (`sk-••••••••abcd`).
- **Chips and tags.** Mint tags are pill-shaped with DM Mono 10sp ink text. Sample prompt chips
  are surface tiles with 14dp radius. The model chip in the top bar is a surface pill with the
  N mark and a mono label.
- **Sliders.** Mint active track, ink thumb, translucent ink track.
- **Progress.** 6dp pill track in translucent ink with a mint fill.
- **Notices and errors.** Raised tile with a hairline. Errors carry a small danger dot and ink
  text that says what happened and what to do. The dot is the only red outside delete
  confirmations.
- **Dialogs.** 28dp radius, background fill, hairline border, title in Funnel Display, actions
  at the end. Destructive confirmations use a red confirm button; delete icons in lists stay
  neutral `muted` until the confirmation step.
- **Bottom navigation.** Flat bar with a hairline on top, four items (Chat, History, Models,
  Settings). The active icon sits in a mint pill and the label turns ink. It hides while the
  keyboard is open so the composer sits directly above the keyboard.

## Calm-UI rules (from Rakazo)

1. **Fewest elements.** No explainer copy that repeats a label. Empty states say what goes here
   and offer one action.
2. **One accent at a time.** Mint marks the user's own words, the active tab, progress and the
   cursor. Buttons are ink. Red appears only the moment a delete is confirmed.
3. **Read first, edit second.** History rows open on tap; rename and delete sit at the end of the
   row. Cloud-only fields (API key, model, base URL) hide when the provider is on-device, and the
   Active model row replaces them.
4. **One page edge.** All text and controls start on the 20dp gutter. Labels above fields sit on
   the field's left edge.
5. **Copy says what happened and what to do.** Errors are plain sentences with a next step.
   Buttons label their result ("Save changes", "Use this model", "Download · 491 MB").
6. **Full-width primary buttons on cards.** Download, Resume, Use this model and Choose a model
   stretch across their card.

## Screen notes

- **Splash.** Wordmark on the page color while settings load (about 0.7 s). The system splash
  shows the N mark on mint.
- **Onboarding.** Three pages in a pager: welcome (headline, live-style chat preview, three
  facts), provider setup (six provider tiles, masked key field, model, base URL for custom),
  model download (three smallest models). Skip is always in the header. Continue validates the
  provider page before moving on.
- **Chat.** Title and model chip in the top bar, new-chat icon at the end. Empty chat shows the
  wordmark, "Ask anything.", a one-line subtitle and four sample prompt chips; on-device with no
  active model shows a single card with "Choose a model". Composer sits at the bottom.
- **History.** Rows show title, mono metadata (`TODAY 14:02 · 4 MESSAGES`) and a one-line
  preview. Rename uses a small dialog with one field. Delete uses a confirmation dialog with the
  message count.
- **Models.** Top bar chip shows local storage used. Each card: name, mono metadata
  (`0.5B · Q4_K_M · 469 MB`), description, RAM note, then one state control block (download,
  progress with pause, paused with resume, verifying, installed with set-active and delete,
  failed with retry).
- **Settings.** Provider select row, conditional cloud fields, system prompt, temperature
  slider (0.0–2.0, step 0.1), context length slider (2–60 messages, step 2), one "Save changes"
  button that becomes "Saved" when there is nothing to save, then About with the wordmark,
  version and a GitHub button.

## Do not

- Do not use violet or any purple tone.
- Do not add shadows, gradients, glass, or decorative icons.
- Do not use downloadable fonts; fonts are bundled in `res/font`.
- Do not show a raw API key after it is saved; show the masked preview only.
- Do not put red on list rows; red belongs to the confirmation step.
