# Cosmetics: card sleeves and duel mats (YGO-279)

Each player picks one **card sleeve** (the back of their face-down cards) and one **duel mat** (under their half of the
field). Both show in every duel they play, to their opponent and to anyone watching. Titles come later, in their own
ticket (board: `cosmetics-titles`).

## Theo's decisions (2026-12-27)

- **Sources:** the player's own uploads first (his players asked for exactly that), plus any card's artwork and a small
  set of designs.
- **Upload cap:** 6 sleeves and 6 mats per player. Deleting one frees its slot.
- **One of each per player**, for every deck. There is no override per deck.
- **Everyone sees uploads**, opponent and spectators included. There is a report button, a site admin can take an
  upload down, and each player has a setting that shows the standard look in place of other people's uploads.
- **Mat placement:** each player's mat sits under their own half of the field.
- **Fitting an upload:** drag and zoom over a frame in the sleeve's or mat's shape. The picture is stored already cut,
  so every viewer sees the same thing.
- **Size guidance on the upload screen.** A sleeve is "a tall picture, the shape of a card, at least 240 × 350
  pixels". A mat is "a wide picture, about 3½ times as wide as it is tall, at least 1600 × 450 pixels". The crop dialog
  warns when the part being cut is smaller than that, because it will look soft.
- **Card art fills the whole sleeve or mat**, and the player frames which part shows by dragging and zooming, as with
  an upload. Some of the art is cut off. Theo first chose to keep it whole in the middle, then changed his mind the
  same day after seeing it, preferring this "for now".
- **Uploads can be named** (Theo, after trying uploads: "the opportunity to name the custom sleeves or the mats would
  be nice"). The name is optional, set when uploading and changeable later.
- **Colours of your own** (YGO-280, Theo, 2026-12-28): the border of your card sleeves, and the outlines and text of
  your half of the field. Ideally from a colour wheel with a hex box; swatches would do. Both are offered.
- **Designs use the site's purples.** The first set, flat gradient patterns in the player's colour alone, looked basic
  and ignored the purple (Theo). The current eight are drawn in the Arena look's indigos, violets and gold, with the
  player's colour as the highlight: Arena, Nebula, Sigil, Scales, Circuit, Sunburst, Night tide and Royal.

## Where things are

| Part | Where |
| --- | --- |
| Choosing your look | Your profile → **Duel look** tab (`pages/DuelLookTab.tsx`, `components/LookPicker.tsx`). Framing by drag and zoom is `components/LookFrame.tsx`, used for card art in the picker and for uploads in `components/LookCrop.tsx` |
| Drawing a look | `components/Look.tsx`: `LookFill`, `CardBack`, `LooksContext`; designs are SVG in `components/LookDesigns.tsx` |
| On the board | `pages/duel/looks.ts` fetches `GET /api/duels/{id}/looks`. `pages/duel/seenLooks.ts` applies the viewer's setting and reports. `Field.tsx` draws the mats (`SideMat`) and the backs. |
| Report | The **Report picture** button under a player's name in a duel, shown while they show an upload |
| Hide others' uploads | The duel's Settings tab: "Other players' uploaded sleeves and mats" |
| Takedown | Admin page → **Reported pictures** (`pages/admin/ReportedUploads.tsx`) |
| Backend | `cosmetic/Cosmetics` (rules), `cosmetic/CosmeticImages` (re-encoding), `api/cosmetic/CosmeticsController`, `api/admin/AdminCosmeticsController`, migrations `V80__cosmetics.sql`, `V81__cosmetic_upload_names.sql`, `V82__look_colours.sql` |

## API

- `GET /api/me/cosmetics`: your sleeve and mat, your uploads of each, the cap and the designs.
- `POST /api/me/cosmetics/{sleeve|mat}/uploads` (multipart `file`, optional `name`): adds an upload, refused with 409
  once you have 6.
- `PATCH /api/me/cosmetics/uploads/{key} {name}`: renames one of your uploads; a blank name takes the name away.
- `DELETE /api/me/cosmetics/uploads/{key}`: deletes one of your uploads. If you were showing it, you're back on the
  standard look.
- `PUT /api/me/cosmetics/{sleeve|mat}`, with one of these bodies: `{kind: "standard"}`, `{kind: "upload", key}`,
  `{kind: "card", passcode, frame?}` or `{kind: "design", design}`. A `frame` is `{x, y, w}`: the cut's top left
  corner and its width, as fractions of the art's width and height. Its height follows from the shape. Without a
  frame, the art shows its middle, as large as fits. `colour` (optional, `#rrggbb`) is the kind's colour (YGO-280): the
  sleeve's border or the mat's outlines and text. Left out, it's the site's own, so saving always sends it.
- `GET /api/duels/{id}/looks`: `{ "0": {sleeve, mat}, "1": … }` for each person's seat, by the league app's player
  number (`player_duel.player`). A bot's seat is left out, so it gets the standard look.
- `POST /api/cosmetics/reports {key}`: reports someone else's upload. Reporting the same one twice counts once.
- `GET /api/cosmetic-files/{key}`: the picture itself. It's public, like card art, and reached only by its random key.
- Admin: `GET /api/admin/cosmetics/reports`, `POST /api/admin/cosmetics/reports/{key}/remove`, and
  `POST /api/admin/cosmetics/reports/{key}/dismiss`.

## Technical calls (mine)

- **Storage of a choice:** `app_user.sleeve` and `app_user.mat` are text. Null is the standard look; otherwise the value
  is `upload:<key>`, `card:<passcode>` (or `card:<passcode>@<x>,<y>,<w>` once framed) or `design:<name>`. Existing accounts start as null, which is the standard look,
  so nothing changes for anyone until they choose. Removing a design from `Cosmetics.DESIGNS` leaves anyone who chose
  it on the standard look; don't do that without moving them first. The frontend's `DESIGN_LABELS` in
  `components/Look.tsx` has the same list.
- **Cutting is done in the browser**, at the stored size (sleeve 240 × 350, mat 1600 × 450, the board's half-field
  shape), and sent as a JPEG. The server never trusts it to be what it claims. `CosmeticImages` decodes it, refusing
  anything Java's image readers can't open (they cover PNG, JPEG, WebP, GIF, BMP and TIFF) and, before decoding,
  anything over 50 megapixels. It then scales and centre crops it to the exact size and re-encodes it as WebP, which
  drops all metadata (EXIF, location). The request cap is 6 MB.
- **Files:** they go in the same store as card images. Production uses the R2 bucket under `cosmetics/<key>.webp`
  (`R2UploadStore`); local work uses `data/cosmetics` (`COSMETICS_DIR`, `LocalDiskUploadStore`). They are served by
  the backend, not straight from the bucket's public domain, so that a removed upload is gone at once: it's cached
  for one day, not one year like card art. Keys are 16 random bytes and are never reused.
- **Deleting:** the file is deleted after the database change commits. A failed upload deletes its file when the
  transaction rolls back.
- **Reports:** one row per reporter per file (`cosmetic_report`). Removing or dismissing an upload closes every open
  report on it, and resolved reports stay as a record. A report hides the upload for the reporter at once, in their
  browser's `localStorage` (`ygo.duel.hiddenUploads`), so they don't have to wait for an admin. The "standard look
  only" setting is `ygo.duel.othersUploads`.
- **Your own uploads always show to you.** Reports and the setting only affect other players' uploads, and only
  uploads: card art and designs aren't user content.
- **Designs** are inline SVG, drawn for each shape: a sleeve at 240 × 350 with a frame and an emblem, and a mat at
  1600 × 450. They use fixed purples and gold, like a physical sleeve, in both themes. Their highlights are
  `currentColor`, which is the player's colour: `--you`, or `--opp` on the opponent's side. They need no files.
- **Card art is framed, not cut into a file.** The framing is stored with the choice, so card art uses no upload slot,
  and the art is shown as an `<img>` sized and moved by it. The art is the 480 px "cover" crop. The server allows a
  0.001 rounding slack at the edges and clamps the framing into the art before storing it.
- **Framing and uploads in the browser:** the picture is an `<img>` in the page, and a load or error event for a
  picture that has since been replaced is ignored. React's StrictMode in dev runs effects twice; the first version
  revoked its file's URL and then reported the file as unreadable (fixed before merge). At the least zoom the picture
  just covers the frame, so a small picture is enlarged rather than leaving a gap, and the crop dialog says by how much.
- **On the board:** a sleeve goes on every face-down card, piles included, in its owner's look (`owner`, else
  `controller`), and on the cards that fly in the animations too (`useBoardAnimations` copies a sleeved back from the
  board). The opponent's mat is turned upside down, as it would be across a real table, and a light veil over a mat
  keeps the zones readable.
- **Seats:** the looks come by the league app's player number, but the board numbers seats the engine's way, which
  seats whoever goes first at 0 (`DuelEngine.start`). The page turns one into the other with the state's `player` and
  the board's `seat` (`pages/duel/seenLooks.ts`). The first version used the backend's numbers as seats, which put a
  player's sleeve and mat on the bot's side whenever the bot went first (Theo found it; fixed before merge).
- **Colours** (YGO-280) are `app_user.sleeve_colour` and `app_user.mat_colour`, `#rrggbb` in lower case, or null
  for the site's own. They go with any look, the standard one included, and the "standard look for others' uploads"
  setting leaves them alone, since they're not pictures.
  - A sleeve's colour is the back's `--card-back-edge`, set on every back of that player's (`CardBack`). The flying
    ghost copies it too.
  - A mat's colour replaces `--side` on the player's half and on an Extra Monster Zone they hold. That colours the
    zone outlines, tints, glows and empty piles, and the half's zone captions and pile labels (`.duel-side.inked`).
    Everyone sees the player's colour there, in place of the usual blue-for-you and pink-for-them.
  - To keep any colour readable in both themes, labels sit on a backing chosen by the colour's brightness: dark for
    a light colour, light for a dark one (`backingFor` in `components/ColourChoice.tsx`).
  - The picker offers swatches, the browser's own colour picker (`<input type="color">`: the macOS colour wheel in
    Safari, Chrome's picker with a hex field and an eyedropper) and a hex box.
- **Upload names** are seen only by their owner, and by a site admin for a reported upload. Opponents and spectators
  see the picture alone, so names need no moderation of their own. At most 40 characters; spaces are trimmed. The
  crop dialog suggests the file's name.
- **Replays** use each player's current look, not the one they had when they played.
- **Text-only mode** (YGO-88) shows the standard look in place of card-art looks. Uploads still show.
- **Sleeves have a sheen:** a light diagonal highlight over every sleeve, whatever its picture, so that a card's art
  or an upload still reads as a sleeved card.
