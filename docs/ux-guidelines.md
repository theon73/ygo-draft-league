# UX guidelines

How the app looks, reads and behaves, so every product (leagues and drafts, the Gauntlet, duels, the deck editor,
the card explorer) feels like one app. New UI follows this. When a page breaks a rule, fix the page while you're there
or note it on the board. Written in YGO-144; change it when a decision changes, in the same ticket.

## 1. Words

- **There are only leagues.** Since YGO-140 a league is one season, so the UI says *league*: "this league's pool",
  "Complete the league", "You aren't playing in this league". The only exception is the season switcher that old
  multi-season leagues show in their header. The same goes for backend error messages, notifications and Discord
  posts, which name a season with `Season.title()` (the league's name, plus " · Season 2" on old leagues; the frontend
  does the same in `formatSummary`). Sports terms like *regular season* stay.
- **People:** *players* (not participants), *commissioners*, *members* (of a league, on the Players tab), *owner*.
  "You" for the viewer: "(you)" after your own name in a list.
- **Title Case for the names of the site's sections and pages:** nav links, the Play and account menus' page entries,
  and page titles (`h1`): "Bot Duel", "Card Database", "My Leagues", "Gauntlet Stats". Small words stay lower case
  ("Create a League").
- **Sentence case for everything else:** headings inside a page, buttons, tabs, actions in menus ("Draft order",
  "Draw again", "Sign out"). Write them that way in the code: the stylesheet shows buttons, tabs, tags and section
  labels in capitals (YGO-247), and screen readers and copied text keep the sentence case.
- **Buttons say what happens**, as a verb phrase: "Complete the league", "Start the draft", "Draw at random". Not "OK"
  or "Submit". A confirm dialog's button repeats the action ("Concede"), not "Yes".
- **Errors say what's wrong and, if it isn't obvious, what to do:** "Add at least two players before drawing seats".
  Use a short sentence with no "Error:" prefix and no exclamation mark. Backend messages show to users as they are, so
  they follow these rules too.
- **Celebrate sparingly.** 🏆 and 🏁 in Discord posts and the champion banner; nowhere else.
- **Numbers and dates:** `toLocaleString()` for counts over 999 and for times. Dates read like "Mon, Dec 8, 2026".
  Times show in the league's time zone when one applies, and say so when they don't.

## 2. Controls

| Need | Use | Not |
| --- | --- | --- |
| Choose one of a list | `components/Select` (options from `components/selectOptions`: `numberOptions`, `zoneOptions`) | a native `<select>` |
| An action menu ("Add a bundle…") | `Select` with `placeholder` and `value=""` | a native `<select>` that resets |
| Choose several | `ChipGroup` (few options, all visible) or `MultiSelect` (many) | a row of checkboxes |
| Several related actions in a toolbar ("Play": Duel a bot, Test hands) | one `Menu` with `text` (a labelled drop-down; items can carry a `hint`) | a row of separate buttons |
| Rare or secondary actions (Duplicate, Delete) | the `Menu` "⋯" | more buttons |
| On/off | a checkbox in a `label.check` | a two-option select |
| A few exclusive views or modes | a `layout-toggle` button group with `aria-pressed` | radio buttons, unless it's a form answer |
| A view preference that changes how things look, not what's there (Spread / Stacked, Cards / List) | `layout-toggle quiet`: no accent on the chosen button | the accent, which draws the eye like an action |
| Explain a setting | `InfoTip` beside its label | a paragraph under every field |
| Explain a table column (a computed value, a rate, an abbreviation that isn't a standard one) | `InfoTip` right after the header text, inside its `<th>` (on a sortable header, after the sort button) | a `title` on the `<th>`: it only shows on a slow hover, never on phones |
| Confirm something destructive or permanent | `useConfirm()` (`danger: true` when it deletes or loses something) | `window.confirm` |
| Report success you can't see on the page | `useToast()` | an inline "Saved!" that never goes away |
| Report a failure | `<p className="bad">` next to the control that failed (or a `bad` toast for background actions) | `alert()` |

`Select` sizes: the default is at least 12rem wide. Use `className="compact"` for numbers and single words, and
`"sm"` inside tables, toolbars and running text. Group long lists with an option's `group` (like `<optgroup>`), show
trees with `indent`, and put secondary detail in `hint` instead of brackets in the label: `{ label: "Snake", hint:
"direction flips each round" }`.

**Buttons:** `primary` for the one main action in a view (at most one per section), plain for other actions, `ghost`
for Cancel and quiet actions, `link` for actions that sit in text, and `sm` in dense places. A destructive action is
a plain button whose confirm dialog is `danger`. Those kinds, and a button with no class at all, are drawn as the
Arena's buttons (the display face, an edge underneath). A button with a class of its own (a tab, a chip, a row, a
card) gets none of that, so give a new real button one of the kinds instead of a new class.

## 3. Layout

- **Page:** `p.crumbs` (where you came from), then `div.section-head.page-head` with the `h1` and any page-level
  control on the right.
- **Sections:** `section-head` with a heading and a `muted small` status on the right; content in a `panel` when it
  needs a frame.
- **Forms:** label/field pairs in `form-grid` (two columns on desktop, one on phones), or `label.field` stacked in
  dialogs. Save buttons go at the end; in dialogs, `dialog-actions` reads right to left: primary Save last, ghost
  Cancel before it, and any secondary actions before that.
- **Empty and loading states:** `EmptyState` (title, one or two sentences, the action that fills it) and `Loading`.
  An empty list never shows as blank space.
- **Loading smoothly** (YGO-216). A page fades in as it opens (styles.css, on `main`'s children), and `Loading` only
  shows after 0.3 s, so quick answers never flash a spinner; neither needs anything from a page. Where the content's
  shape is known and the page is a landing spot (Home, My leagues, a league's Overview), draw it with `Skeleton`
  blocks in the real layout's classes, sized like what replaces them, wait for all its sections, then show them
  together in a `.appear` wrapper instead of section by section. Keep the heading the same component across both, so
  it doesn't redraw. Nested layouts each draw the outline of what's below them (YGO-278: the league bar, then the
  season's pills and tabs, then Overview, `pages/leagues/LeagueSkeletons.tsx`), and use what's already kept to get
  it right: the list of your leagues has a league's name and its season's status before the league itself answers. Opacity only: no transforms on page wrappers, which
  would break `position: fixed` inside them. Anything that animates honours `prefers-reduced-motion`.
- **Notes:** `muted small` for supporting text under a control. Keep it to one or two lines; longer explanations go in
  an `InfoTip`.
- **Workspaces fit the window** (YGO-176). A screen you work in rather than read (the deck editor, the live draft
  (YGO-177), the duel screen (YGO-202)) fills the window from tablet width up: the footer goes, the page never
  scrolls, and each panel scrolls on its own. The top bar stays exactly as on every other page (YGO-229). Its header is one toolbar row. **Its sections keep a fixed size**: the
  space each takes comes from the window alone, never from what it holds, so nothing moves as you work; a crowded
  section overlaps its items instead of growing (the deck editor: 10 cards wide by 5 rows, 4 for the Main Deck and one
  that Extra and Side share, as in Dueling Nexus; the search panel takes the leftover width). Long result lists load
  as you scroll ("All") rather than all at once. **One layout for every device:** a phone gets the same parts stacked,
  never a separate page, so the two can't drift apart (Theo, YGO-177). Switch it on with the `workspace` class on `<html>`
  while the screen is open (`useWorkspace` in `DeckPage`). On a phone, a workspace stacks and scrolls like any page.
  The duel board sizes its zones to the space it has, width and height (a size container), and a window taller than
  wide puts the side panel under the board. A page around a workspace (the watch page of a match) joins its header to
  the workspace's top line rather than stacking above it. A lobby with a history (Bot Duel, Player Duel) is a workspace
  too: its form on the left, the history in a narrower column on the right that scrolls on its own.
- **Cards are shown as cards.** Where you pick cards (search results, the deck), the art leads and the name sits under
  it; a compact list with stats is an option, not the default.
- **Phones (390px) are a first-class layout.** Everything wraps, nothing scrolls sideways except wide tables (inside
  their own scroller), and tap targets stay at least 2rem tall.

- **Top bar:** the logo (home), then **Play ▾ · Leagues · Decks · Card Database** (and **Admin** for site admins,
  YGO-228: their tools in one page, each also kept where it was), then the bell and your avatar.
  A new game mode goes under *Play* (`PLAY` in `App.tsx`, with a one-line hint), not into its own top-level link; if
  Play grows long, split it into groups or promote a mode then. Things about *you* (profile, friends, avatar,
  sign out) go in the avatar menu (`AccountMenu`). Both use `components/HeaderMenu`.

## 4. Colour and type

- Only the tokens in `styles.css` `:root` (`--bg`, `--surface*`, `--text*`, `--accent*`, `--border*`); no new hex
  values in components. `--accent` marks the one thing that matters most in a view (the primary button, your turn,
  the current item); don't use it for decoration.
- `--text-3` is for icons, placeholders, small labels and disabled text, never for something people must read.
- Tier colours (`tier-1`…`tier-6`) mean Gauntlet tiers only.
- The whole site wears the Arena look (YGO-238 for the duel screen, every page since YGO-246), dark or light, chosen
  in the account menu or a duel's Settings (`theme.ts`; this browser remembers it). `<html>` carries `data-theme`
  (`index.html` sets it before the first paint), `:root` holds the dark values and `html[data-theme="light"]` the
  light ones, so styles that use tokens get both themes for free. **Check every UI change in both themes.**
  - Roles beyond the basics: `--you` and `--opp` (each player's colour), `--hot` with `--hot-ink` on it (the yellow
    fill for what you can do now), `--good-ink` and `--bad-ink` (text on a `--good` or `--bad` fill), `--scrim` (the
    backing of a label over card art or the board), `--glow` (a glow's colour, as `rgba(var(--glow), 0.4)`) and
    `--font-display` (headings, Life Points, stats, phases).
  - On the light theme `--accent` is violet, because yellow text can't be read on a pale page: use `--hot` only as
    a fill, never as text. On the dark theme `--accent-wash` is a lighter indigo, not a yellow tint (yellow over
    indigo turns brown); pair it with `--accent-line` when the highlight needs the accent's colour.
  - Never write "white" or "black" for text on a fill, or a dark backing over a picture: use the fill's ink token
    and `--scrim`. A drawn object (a card back, a coin, a die, a token's face) keeps its own colours in both themes.
- The shapes (YGO-247), the same on every page as on the duel screen. Reuse these; don't draw a new box, tag or
  switch.
  - **Sky:** the night behind every page is `body`'s, so a page or a section has no background of its own. Stars
    show only beside the page's column.
  - **Panel:** `panel`, or on a box with its own class `background: var(--weave), var(--surface)`, `--border`,
    `--radius` and `box-shadow: 0 3px 0 var(--edge)`. A box inside a panel is plain (no weave, no edge). Every box
    that stands on the sky by itself is a panel (YGO-249): a deck tile, an offer card, a roster column, a toast.
  - **Buttons:** a button with no class, or `primary`, `danger`, `sm`, `ghost`, is an Arena button (capitals, a
    pressed edge). A button that is a row or a picture (a menu entry, a conversation, a setup step, an art to
    pick) has no class and stays plain because its list is named in the stylesheet's Arena-button rules: a new
    list of that kind is added there, or its buttons get a class of their own.
  - **Chips:** a filter chip (`button.chip`) is a rounded pill, on or off. A pill is something to switch; a slanted
    tag is a label. Don't slant a control.
  - **Headings:** a page's `h1` carries the slanted yellow mark by itself. `h4` and `h5` are small labels in
    capitals over a section; a heading that is a name or a sentence is an `h3`, or is listed with the dialog's and
    the empty state's where `h4` is styled.
  - **Tags:** `badge` and `pill` are slanted with upright words. The shape is drawn behind the words, so a new
    variant sets `--tag-bg`, `--tag-ink` and `--tag-line`, never `background` or `border`. `badge you` marks you.
  - **Tabs and switches:** `nav.tabs` is one track with the open tab lit (`small` for tabs inside a page);
    `layout-toggle` is the same for a two- or three-way view switch.
  - **Yours is in your colour:** your row, your match, your column and your name use `--you` (`--you-wash`,
    `--you-line`), as your side of the field does. Yellow (`--hot`, the accent) means something to do: a primary
    button, a "Needs you" row, your pick. Pink (`--opp`) on a "Needs you" row is a person waiting on an answer.
    Your own chat bubbles are tinted in your colour too.
- The duel field (YGO-239): the mat (`.duel-mat`: both sides and the row between them) is tilted from 761px up
  and flat on a phone, so anything placed inside it must work at both; hands and everything else stay upright. A
  zone's colour comes from `--side`, set to `--you-rgb` or `--opp-rgb` by its side; use `rgba(var(--side), …)` for
  anything that belongs to one player. A card's place in your fanned hand is `pages/duel/fan.ts`. The hand uses the
  `rotate` and `translate` properties, not `transform`, which the animations own.
- The duel's HUD (YGO-240, `pages/duel/Hud.tsx`): from 761px up the board is a grid with a left column (`--hud-w`:
  the players' panels and the turn marker) beside the field, and the zones' size takes that column off the width; on
  a phone the panels are bars above and below the field. A phase is written as a word where there is room and by
  its short name on a phone (both are in the markup; the stylesheet shows one). A breakpoint that changes what is
  rendered, not how it looks, reads `hooks/useMediaQuery`; the phases' place for Master Rule 4 and 5 is the one case.
- The duel's panels and dialogs (YGO-241): a panel is a rounded box with the panel texture (`--panel-tex`); what is
  asked over the board is a `Dialog` (`pages/duel/PromptDialog.tsx`) with its answers in `.duel-buttons`, which
  styles them: an edged button, and `primary` is the yellow one (`--hot`) for the answer that goes on, in both
  themes. Don't restyle a button inside a dialog by hand. A card's type chip takes its frame's colour from the
  `--frame-*` tokens (`pages/duel/cardFacts.ts`). Hints say a card with something to do has a "lit outline", not a
  gold one: it is violet in the light theme. A band across the board (the turn, the result) puts its slant on the
  text's `::before`, because the entrance animation owns the text's `transform`.
- The duel's motion (YGO-242): what happens on the board is planned in `pages/duel/animations.ts` (pure, tested)
  and played by `useBoardAnimations.ts`; an effect over the board (a ring, a flash, shards) is a few elements in
  the `.duel-fx` layer, coloured by `--fx-rgb` (the player's colour, read from the zone's `--side`), animated once
  and removed. Give a new effect a length that is a part of its cue's, so it follows the Speed setting. Motion that
  never ends (the drifting specks, the breathing phase light, bobbing hand cards) is CSS, only under
  `.duel-board:not(.still)` and `prefers-reduced-motion: no-preference`, and only animates `transform`, `opacity`
  or a small element's shadow. Sounds are made in `pages/duel/sound.ts`; there are no audio files.
- An ace's intro (YGO-243): the one moment that takes the whole board. It is a fixed length (`ACE_MS`, like the turn
  banner: it is read, not watched), one button a click takes down, in its player's colour, and it plays once per
  player per duel. Don't add other full-board interruptions without the same three things: rare, skippable, and a
  switch in Settings. In the deck editor the ace is chosen on the card panel, beside the cover. Card art is square
  and is never cropped to fit a shape (Theo, 2026-12-23): the intro's slanted frame is wider than the picture and
  fills its corners with a blurred copy of it.

## 5. Accessibility

- Every control has a name: a visible `<label>`, or `aria-label` / `ariaLabel` when the context makes it obvious to
  sighted people ("Sort", "Per page").
- Everything works from the keyboard. `Select`, `useConfirm` and the dialogs handle focus; custom widgets copy them.
- Don't rely on colour alone: a status gets a word or an icon as well.

## 6. Before handing over a UI change

1. Look at it at 1280px and 390px wide (the browser's device mode, or headless Chrome screenshots).
2. Check it on an old league (the dev seed's "Second season" has two seasons) as well as a new one.
3. Read every new string against §1.
