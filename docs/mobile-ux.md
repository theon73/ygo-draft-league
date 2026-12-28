# Mobile UX (YGO-281 to YGO-285)

Theo's players, December 2026: on a phone the site is "playable but poorly optimized: hard to interact with and read
text". This is what a phone-sized audit found, what each ticket changed, and the calls that came up on the way.

**Audited:** 28 Dec 2026, overnight. A live practice duel against the bot, on a phone held upright (390 × 844) and
sideways (844 × 390), with touch on. Also Home, Bot Duel, a league's Overview, a draft, Decks and the Card Database.
Two things were measured on every screen:
- **Small taps:** anything to tap that's under 44 px either way. That's Apple's minimum; Android's is 48.
- **Small text:** anything under 12 px.

## What the audit found

### The duel, upright

- **Room:** the site's top bar stays pinned at the top during a duel, about 150 px of an 844 px screen. The duel's own
  line under it adds about 100 more, and "Concede" wraps onto a line of its own. Once you scroll, the bar hides the
  opponent's half.
- **Tiny text:**
  - Zone captions ("Field Zone") are 5.8 px, pile labels ("GY 0", "Deck 35") 7.3 px and phase names 8.7 px.
  - The "commissioner" / status badges elsewhere on the site are 10 px.
- **Tiny taps:**
  - Hand cards are 33 × 41 px; zones and piles 33 × 33.
  - Copy link to watch and Concede are 15 px tall.
  - The tabs are 24 px tall.
- **Reading a card:** its text is in the side panel, which on a phone is about a screen and a half below the board,
  under Battle / End turn and the tabs. While a choice sheet is open (a search, a target), that panel is covered, so
  the cards you're choosing between can't be read at all.
- **Choosing a zone:** every summon asks for a zone, on 33 px targets. The bar says "click a highlighted zone" on a
  touch screen; elsewhere it says "click a card with a lit outline", and prompt sheets say "Click the card to use its
  effect".
- **The lit phase:** the highlight behind the current phase ends up between two phases after the screen changes size
  (turning the phone, the keyboard). It's placed after each move, never on a resize.

### The duel, sideways

The phone gets the desktop layout: it goes by width alone, and a phone on its side is 844 px wide. Squeezed into 390 px
of height:
- the turn marker and the column of phases sit on top of both players' panels, hiding both Life Point totals and Bob's
  name;
- pile labels run into each other ("Banished 0 eyard 0", "Gravey Banished 0");
- the top of the field (the opponent's hand) and the bottom (the prompt bar) are cut off;
- the card panel shows only the top of the card's picture, and its text is out of sight.

### Elsewhere

The league pages, decks and the Card Database read reasonably upright. Their problems are small taps:
- the top bar's links are 14 px tall;
- `sm` buttons ("Report", "Full schedule") are 26 px tall;
- info tips and checkboxes are 15 px;
- the messages bubble covers the right edge of match cards.

## The tickets

| Ticket | What | Status |
|---|---|---|
| YGO-281 | A duel on a phone goes full screen: no site top bar or footer, the duel's own slim line with a menu | committed |
| YGO-282 | A layout for phones held sideways, the lit phase following a resize, a one-time tip to turn the phone | committed |
| YGO-283 | Reading cards on a phone: the text in the tap menu, a Read button in choice sheets, press and hold for a full-screen card | committed |
| YGO-284 | A duel that's easier to read and tap upright: label sizes, bigger hand cards and zones, "tap" in place of "click", Leftmost free, Use it | committed |
| YGO-285 | Taps and small text across the rest of the site on phones | committed |
| YGO-286 | From Theo's phone: the Play menu's descriptions ran off the screen; sideways never showed on an iPhone with a notch | committed |
| YGO-287 | From Theo's phone: sideways with Safari's bars showing, the field ran off the bottom of the screen | committed |

Theo's calls before the work (28 Dec):
- hide the top bar in duels on phones;
- make sideways the best phone layout while still fixing upright, with a one-time tip suggesting it;
- for reading cards, do all three: the menu, a Read button and press-and-hold;
- keep asking for zones, with bigger targets and a "Leftmost free" shortcut.

### YGO-281: the duel full screen on a phone

**Problem:** the top bar took about a fifth of an upright phone, all duel long, and covered the opponent's half when
scrolled.

**Change:** on a phone, held either way, the top bar and footer are gone during a duel (`html.duel-screen`).
- The duel's line is the bar: "← Duels" (or the match), the turn, and a Menu button.
- The menu has Copy link to watch and Concede (each with a one-line hint), then the site's pages: Home, Gauntlet, Bot
  Duel, Player Duel, Leagues, Decks and Card Database.
- Its items are 44 px tall.
- Desktops and tablets keep everything as it was.
- A challenge from another player still pops up: its toasts live in the top bar, which stays in the page, empty.

**Phone means** up to 760 px wide, or sideways: a screen under 500 px tall with a finger for a pointer, so a short
desktop window keeps its top bar.

**For Theo:**
- **No bell or account menu in a duel:** both are gone on a phone, so there's no way to see notifications without
  leaving. The menu could show them if you'd like.

### YGO-282: a phone held sideways

**Problem:** sideways, a phone got the desktop layout squeezed into 390 px of height.
- The turn and the phases sat on top of both players' Life Points.
- Pile labels ran together.
- The top and bottom of the field were cut off.
- The card panel's text was out of sight.

**Change:** a layout of its own for a short, wide screen with a finger for a pointer. The field takes the screen's
whole height.
- **Left column:** each player is a strip (name, picture, Life Points, bar), with the turn as a tag and the phases in a
  tight column between them.
- **Field:** zones are 41 px on an 844 × 390 phone, against 33 px upright. Piles use their short labels ("GY 3").
- **Right column, top to bottom:**
  - "← Duels" and the Menu;
  - what's asked (the bar that sat under your hand);
  - the card panel, with a small picture and the text beside and under it, scrolling on its own;
  - Battle and End turn side by side.
- **Shorter screens:** at 360 px or less (a browser's bars showing) the left column tightens further. Checked at
  780 × 330.
- **Pre-Master Rule 4 duels** (the 2008 format, no Extra Monster Zones): the phases stay a row across the field's
  middle, and the left column holds the players and the turn.
- **How:** `.duel-layout` becomes `display: contents`, so the page itself is the grid and the duel's line sits over
  the right-hand column only. The bar of what's asked is rendered in that column, not in the field
  (`SIDEWAYS` in DuelPage.tsx, the same query as the stylesheet's).

**The lit phase** now follows a resize (a ResizeObserver on the strip). It had stayed where the phase was before the
phone turned.

**The tip:** on a phone held upright, once: "Turn your phone for a bigger board", with a ✕. Turning the phone counts as
seeing it. It's stored in this browser (`duel.rotateTip`).

**For Theo:**
- **Small phones:** the sideways layout starts at 761 px wide, where the site's desktop rules start. Phones narrower
  than that when sideways keep the upright layout, and the tip doesn't show on them. The iPhone SE (667 × 375) is one;
  the iPhone 12/13 mini (812 × 375) gets the new layout. Bringing them in means moving the desktop rules off a width-only breakpoint, a bigger
  change. It's worth it only if your players have such phones.
- **The opponent's deck name is hidden sideways:** a bot's "Skill Drain (March 2008)" line didn't fit the strip. It's
  still in the log and upright.
- **Dialogs cover the field:** a choice sheet sideways sits over the field, not in the right-hand column. YGO-283's Read
  button makes the cards in it readable.

### YGO-283: reading cards on a phone

**Problem:** upright, a card's text was in the side panel, a screen and a half below the board, and a choice sheet
covered it. The cards in a search or a cost couldn't be read before choosing.

**Change:** all three of Theo's ways.
- **Tapping a card, upright:** its menu is a sheet along the bottom of the screen, with the card above its moves:
  - the picture, type, stats and full text (scrolling if long);
  - then Normal Summon / Set / … as 44 px rows, and Cancel.

  A card with no move to make (an opponent's face-up card, yours on their turn) opens the same sheet with its text and
  Close. Desktops and sideways phones keep the small menu at the pointer: there the panel beside the board has the text.
- **Read, in a sheet:** every card in a choice sheet (a search, a cost, a chain, a pile, an effect's yes/no) has a
  Read strip under it on touch screens. It opens the reader over the sheet. Screens with a mouse don't show it: hovering
  still fills the panel.
- **Press and hold any card** (on the field, in a hand, in a sheet) for about half a second: the reader opens, with a
  short buzz where the phone supports it. The finger lifting doesn't count as a tap, so the card's menu doesn't open
  too.
- **The reader:** the card full screen, large picture and full text, with Close. A tap outside it or Escape also
  closes it. Sideways, the picture goes beside the text.

**Fixed on the way:** the card menu closed whenever the window changed size. A phone's browser does that when its address bar
slides in or out on a scroll, so the menu could close under your finger. Now only a change of width (turning the
phone) closes it.

**For Theo:**
- **The tap menu sideways:** I kept the small menu at the pointer there, with no text in it: the card panel right
  beside the field shows the text. Say if you'd rather have the sheet there too.
- **Hold time:** about half a second (450 ms), the usual press-and-hold length. Easy to change (`HOLD_MS` in
  `CardReader.tsx`).

### YGO-284: a duel upright that can be read and tapped

**Problem:**
- Zone captions were 6 px and pile labels 7 px.
- Hand cards were 33 × 41 px to tap, lit zones 33 px.
- Every summon asked for a zone, and every hint said "click".
- An optional effect had no Yes button: you tapped the card.
- The Battle button stayed gold while it was off.

**Change, upright (up to 760 px wide):**
- **Labels:**
  - zone captions use one word ("Field", "Pend", "EMZ") at a size that can be read;
  - pile labels go from 7 to 9 px ("GY 3");
  - the side panel's tabs are 40 px tall.
- **Hand:** cards are 1.4 zones wide, 50 × 76 px on a 390 px phone. A long hand overlaps, as on a desktop, instead of
  wrapping to a second row.
- **Zone picks:**
  - a lit zone's hit area reaches into the gaps around it, and it sits above its neighbours;
  - the bar's buttons are 44 px tall.

**Change, everywhere:**
- **"Leftmost free":** the button is in the bar whenever one zone is asked for, a Set included. It picks your leftmost
  free Main Monster or Spell & Trap Zone; an Extra Monster or Pendulum Zone comes only after those
  (`leftmostZone`, with tests).
- **"Tap" on touch screens:** every duel hint that said "click" says "tap" there (`tapWord.ts`). The empty card panel
  says "Tap a card to read it here" on a phone and "Hover over a card…" with a mouse.
- **Optional effects:** the dialog has Use it and Don't use it buttons. Tapping the card still uses it.
- **The Battle button off:** it's plain (no gold, no stripes) while you can't use it.

**For Theo:**
- **"EMZ" and "Pend":** the captions use the community's short names, as the piles already did with "GY" and "Ban".
  Desktop keeps "Extra Monster Zone".
- **"Leftmost free" on desktops too:** it's useful with a mouse as well. Say if it should be phones only.
- **"Use it" and "Don't use it"** replace the old "No" (the folded dialog already said "Don't use it").

### YGO-285: taps and small text across the site

**Problem:**
- The top bar's links were 14 to 22 px tall, small buttons ("Report", "Full schedule") 26 px, tabs 25 px, tick boxes
  and info tips 15 px.
- Badges ("commissioner") and pills ("In progress") were 10 px.
- The messages bubble covered the end of the page.

**Change:**
- **With a finger for a pointer** (any width, tablets included):
  - small buttons, page tabs and ⋯ menus are at least 40 px tall;
  - chips and toggles ("Bot decks / Your decks") are 36 px;
  - tick boxes are 19 px, with more room around their labels;
  - the footer's links are taller.
- **Hit areas that change nothing on screen:** the top bar's links, the bell, the breadcrumb and info tips reach about
  12 px further than they're drawn. A taller top bar would have pushed every page down.
- **On a phone:**
  - badges and pills are 11 to 12 px;
  - pages with the messages bubble leave room under their end, so the last card can scroll clear of it.

Desktops with a mouse are unchanged.

**For Theo:**
- **40 px, not 44:** Apple's minimum is 44 px. At 44 the league pages' rows of "Report" buttons and the tab track got
  bulky; 40 is what Material's dense layouts use. Easy to raise in the `(pointer: coarse)` block at the end of
  styles.css.
- **Not changed:**
  - inline links in sentences (exempt from tap-size guidance, and growing them moves text);
  - the Card Database's long filter lists, which are taller now (each tick box row is 36 px) but stay folded inside
    "More filters".

### YGO-286: fixes from Theo's phone

**Problems (Theo, 28 Dec, on his own phone):**
- The Play menu's descriptions ran past the right edge of the menu, and some ran off the screen.
- Held sideways, the duel showed a board bigger than the screen: Theo could look closely at his own side but not see
  the whole field, so upright was the better view.

**Causes:**
- **Play menu:** on a phone the top bar's links are kept on one line (`white-space: nowrap` on `.topnav`), and the menu,
  which sits inside the nav, inherited it. Each description was one line up to 377 px wide, in a 290 px menu.
- **Sideways:** the page didn't ask for the whole screen (`viewport-fit=cover`). Without it, Safari on an iPhone with a
  notch holds the page in from both sides when the phone is turned: an iPhone 14's 844 px becomes about 750. That is
  under 761 px, where the sideways layout starts, so the phone got the upright layout stretched to full width, with
  zones sized to the width and a board several screens tall. My checks emulated the full 844 px, so they never saw it.

**Change:**
- The Play menu wraps its descriptions on phones.
- A duel asks for the whole screen while it's open (the duel page adds `viewport-fit=cover` to the viewport tag and
  takes it off when you leave). Its edges keep clear of the notch, the rounded corners and the home bar
  (`env(safe-area-inset-*)`): the page, the sheets at the bottom and the full-screen card. Other pages are unchanged.

**For Theo:**
- **Needs a real iPhone:** headless Chrome has no notch, so I could only check that the duel page sets the tag and
  puts it back, and that nothing moves where there is no notch. Turn a duel sideways on your phone: you should now get
  the layout with the Life Points on the left and the panel on the right, the whole field on screen.
- If sideways still shows the upright layout, your phone is narrower than 761 px even at full width (an iPhone SE or
  mini). That case is the bigger change noted under YGO-282.

### YGO-287: sideways with Safari's bars showing

**Problem (Theo's screenshot, 28 Dec):** with YGO-286 the sideways layout showed on his iPhone, but with Safari's
address and tab bars showing the field ran off the bottom: his hand, his Life Points and Battle / End turn were cut
off.

**Causes:**
- **The page's height:** a duel (any workspace page) is the visible height (`body { height: 100dvh }`), but the
  site-wide `body` and `#root` rules keep a `min-height: 100vh`, and a minimum beats a smaller height. On iOS Safari
  `100vh` is the height with the browser's bars hidden, so the page was taller than what shows and its bottom was cut
  off. In Chrome `vh` and `dvh` are the same, which is why my checks never saw it.
- **Too little room:** what's left is about 280 px of the screen's 390, and 21 px of that is the home bar's margin.
  The left column (both players, the turn and six phases) needed about 290, and the field's zones stopped shrinking at
  30 px.

**Change:**
- Workspace pages drop the 100vh minimum (desktops are unchanged: there the two are the same).
- Sideways on a screen 320 px tall or less:
  - each player's strip is the name over the Life Points, without the picture;
  - the turn and phases are tighter;
  - zones may shrink to 20 px;
  - the right-hand column's line, tabs and buttons are a little shorter, so the card panel keeps about 100 px.

**Checked** at 844 × 280 with the iPhone's side and bottom margins added by hand (headless Chrome has no notch): the
whole field, both players, the card panel and Battle / End turn fit, and the tap menu opens inside the screen.
844 × 390 and 780 × 330 are unchanged.

**For Theo:**
- **Buttons:** at that height the right-hand buttons and tabs are 32 to 36 px tall, under the 40 px used elsewhere. Hiding
  Safari's bars (scroll, or aA → Hide Toolbar) gives the roomier layout.

## For Theo, all in one place

**Settled (Theo, 28 Dec):** keep all six as built.

1. **YGO-281:** no bell or account menu in a duel on a phone. Should the duel's Menu show notifications?
2. **YGO-282:** phones narrower than 761 px sideways (the iPhone SE) keep the upright layout; bringing them in is a
   bigger change. And a bot's deck name is hidden in the sideways player strip.
3. **YGO-283:** the tap menu is a text sheet only when upright; sideways it stays the small menu, with the text in the
   panel beside the field. Hold time is 450 ms.
4. **YGO-284:**
   - the "EMZ" and "Pend" captions on phones;
   - "Leftmost free" shows on desktops too;
   - the effect dialog says "Use it / Don't use it".
5. **YGO-285:** taps are 40 px rather than Apple's 44.
6. **YGO-286 and YGO-287:** try a duel sideways on your phone again, with Safari's bars showing and hidden: the whole
   field should fit both ways. With the bars showing, the right-hand buttons and tabs are 32 to 36 px tall, a little under the
   site's 40.

**Not done:** a turn passing unseen when you've scrolled away from the board upright. With the top bar gone in a duel
(YGO-281), the board fills more of the screen, so I left it. It's worth asking players whether it still happens.

**How it was checked:** each ticket was screenshotted on a phone held upright (390 × 844) and sideways (844 × 390, and
780 × 330 for a browser's bars), with touch on, plus a desktop (1280 × 800). The duels were live ones against the bot:
Master Rule 5 and Master Rule 3, the latter for a board with no Extra Monster Zones. Everything ran on a copy of the dev
database, on my own ports. The frontend tests and build pass after each ticket.
