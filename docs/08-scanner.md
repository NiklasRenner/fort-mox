# The card scanner

This page covers how a card held in front of the phone becomes a row in the collection: the capture loop on the phone, recognition on the PC, the models and the fingerprint index, sessions and stored photos, and the "Add scanned cards" flow.

What a rebuild must not get wrong:

- The numbers belong together. The score thresholds (100 / 50 / 25) only mean something with the exact image sizes, contrast step, keypoint counts, ratio test and RANSAC tolerance listed here.
- The fingerprint index is only valid for one model and one preprocessing. Changing either means rebuilding the index.
- The picture check decides. A name read from the card can only support a card that the picture check also found.
- Only the short "is there a card?" question blocks the user. Reading happens in the background, and no kept scan is silently dropped as a double.
- Each photo is saved with the guess, its guide and the final label. It is the only test data for recognition, and it is not in the backup.
- Doubt is only shown while scanning. The verdict and the other candidates are not stored, so the add flow cannot show them (see [What the add flow does not show](#what-the-add-flow-does-not-show)).

## Overview

```mermaid
flowchart TD
  A[Camera, sample every 120 ms] --> B{Still for 400 ms?}
  B -- no --> A
  B -- yes --> C[Take frame. Send 720 px copy: probe]
  C -- no card --> D[Wait 700 ms, allow a new try]
  D --> A
  C -- card --> E[Tick and white flash: next card]
  E --> A
  E --> F[Send full frame in background]
  F --> G[Shortlist by fingerprint]
  G --> H[Check with SIFT and RANSAC]
  H -- not sure --> I[Read name, check those cards too]
  H --> J[Pick printing by collector line]
  I --> J
  J --> K[Save photo, guess and label. State: pending]
  K --> L[Add scanned cards]
  L --> M[Collection, and a deck if asked]
```

The phone does no recognition. It runs a web page that takes pictures and sends them to the PC over HTTP. The backend does everything else inside the Java process, with ONNX Runtime 1.32.0 and OpenCV 4.9.0 (the `org.openpnp:opencv` package, native libraries included).

---

## 1. The capture loop on the phone

### Opening the camera

`Camera.start` asks for video only, with these constraints (`cameraVideo` in `lib/camera.ts`):

| Constraint | Value |
|---|---|
| Camera | `facingMode: {ideal: 'environment'}`, or `deviceId: {exact: <saved lens>}` |
| Width, height | ideal 1920, ideal 1080 |

They are wishes, not demands. The frame that is sent has whatever size the browser delivers (`videoWidth` x `videoHeight`), normally portrait when the phone is upright. Nothing is set for focus, exposure, white balance, zoom, frame rate or HDR.

- If a saved lens cannot be opened, the saved choice is deleted and the default back camera is tried once.
- Without `getUserMedia`, the message depends on whether the page is secure. On plain http it tells the user to open the https address.
- The camera starts by itself when the page opens. If that fails, a "Start camera" button stays, with the error under it.
- There is no handling for a camera track that ends by itself, and no request to keep the screen awake.

### Guide geometry

The video fills the screen and is cropped to fit (`object-fit: cover`). The guide is a card outline on top of it (`.live-guide` in `styles.css`):

| Property | Value |
|---|---|
| Width | the smaller of 62% of the screen width and `62% of screen height x 63 / 88` |
| Shape | 63 : 88 |
| Centre | 50% across, 47% down |
| Corners | radius 4.75% / 3.5% |
| Around it | dimmed, black at 45% |

The width is about 60% of the picture so the card is held at a distance where the phone can still focus (comment in `styles.css`).

`guideInFrame` turns the guide from screen pixels to fractions of the camera frame:

```
s  = max(viewW / videoW, viewH / videoH)
ox = (viewW - videoW * s) / 2      oy = (viewH - videoH * s) / 2
x  = (guide.x - ox) / s / videoW   y  = (guide.y - oy) / s / videoH
w  = guide.w / s / videoW          h  = guide.h / s / videoH
```

It is sent as `"x,y,w,h"` with four decimals. The PC ignores a guide and uses the default (see the constants) when it is not four numbers, w or h is 0.05 or less, x or y is under -0.5, or x + w or y + h is over 1.5 (`LiveScanService.parseGuide`). Example: a 1080 x 1920 frame on a 390 x 844 screen gives about `0.2453,0.2699,0.5093,0.4002`, so the guide covers about 550 x 768 pixels of the frame.

### Deciding when to shoot

Every 120 ms, unless the page is hidden, the guide area is drawn to a 48 x 66 canvas. It is made grey with `(77 R + 150 G + 29 B) >> 8` and given to `DarkWatch` and `SteadyDetector` (`lib/liveScan.ts`).

The detector first averages 2 x 2 blocks, which gives 24 x 33 values (rounded down). This makes a slightly shaky hand still count as still. All its measurements use that small picture:

- *contrast*: the population standard deviation of the grey values.
- *difference*: the mean absolute difference between two pictures, in grey levels.
- *motion*: difference from the previous sample, divided by the contrast now. The first sample counts as motion 1.

| Constant (`STEADY_DEFAULTS`) | Value | Meaning |
|---|---|---|
| `stillRel` | 0.25 | motion below this is "still" |
| `stillMs` | 400 | how long it must be still |
| `minContrast` | 14 | below this the guide counts as empty |
| `changeDiff` | 18 | difference from the last shot that means something new is there |
| `swapMotion` | 0.4 | motion after a shot that means the card is being swapped, even if the next one looks the same |
| `awayDiff` | 30 | difference from the last card that means it clearly left the guide |

For each sample, in this order (`SteadyDetector.push`):

1. If there was a last card and it has not left yet: it has left when contrast is under 14, or the difference from it is 30 or more.
2. If a shot is stored: when the difference from it is under 18 and there is no swap, answer `waiting`. A swap needs contrast of at least 14 and motion of at least 0.4. Otherwise forget the shot and go on.
3. Contrast under 14: `empty`, and the still timer is cleared.
4. Motion 0.25 or more: `moving`, and the still timer is cleared.
5. Still for less than 400 ms: `steady`.
6. Otherwise store this sample as the shot and answer `capture`, once.

`swapMotion` exists so that a second Swamp, or a card in dim light, is still seen as a new card. The detector cannot tell a card from a table. A dark full-art card looks much like a dark cloth, so the PC decides that.

Two consequences: at one sample per 120 ms, 400 ms of stillness takes at least four sample steps after the first still sample. And a scene with contrast under 14 is never shot automatically, only with the shutter button.

### Taking the shot

`Camera.capture` runs on `capture`:

1. If another shot is still being checked, or the video is not ready, retry later without a message.
2. If 3 cards are already being read (`MAX_READING`), show "Catching up…" and retry later.
3. Draw the whole video frame, at full size, to a canvas.
4. Make a copy whose longer side is at most 720 px (`PROBE_SIDE`, never scaled up) and encode it as JPEG, quality 0.7.
5. Encode the full frame as JPEG, quality 0.85. The code comments put it at about 0.5 MB.
6. Free both canvases at once by setting their size to 0.
7. Send the small picture to `POST /api/scans/live/probe`. Time limit 4 s (`PROBE_TIMEOUT_MS`).
8. No card (corner score under 1.5, see step 0 below): show "No card seen: hold it in the frame" and retry later.
9. Card: tell the detector (`cardSeen`), tick, flash, and hand the full frame to the background read. The user can move on.

"Retry later" means: wait 700 ms (`RETRY_MS`), clear the message, and forget the stored shot so the next steady moment is tried even if nothing changed. The same happens when encoding fails ("Couldn't take the picture, trying again…") or the PC does not answer ("Can't reach the PC, trying again…"). Without this the scanner would show "next card" for a card it never took.

The probe looks at the whole frame, not only the guide. Both pictures come from the same canvas, so the PC reads exactly the frame that was checked.

"Take this picture now" (the round shutter button, also under *More*) does not wait for an earlier shot or for the 3 reads, and skips steps 4, 7 and 8. It also stores the current sample as the shot, so the detector then waits for the next card.

### Reading in the background

`LiveScanPage.onFrame` adds a row with state "reading" and sends the full frame to `POST /api/scans/live` with `file`, `guide`, `sleeve` and `force`. `force` is always `true`, because the probe already answered that question. So the server's own "no card" answer never happens with this client.

- Time limit 12 s (`LIVE_TIMEOUT_MS`). A comment says a card is read in about 2 s, so a request that takes much longer is taken to be lost. Phones can lose a request without any error when Wi-Fi dozes.
- On any failure the same bytes are sent once more. The server recognises the same file by its SHA-256 and does not list it twice.
- Inside each time limit, `api/client.ts` also retries refused connections and answers 502 and 504 after 0.5, 1, 2, 3 and then 5 s.
- After the second failure the row becomes an error and the buzz plays. The server may still finish and keep the card.

### Repeats

`cardSeen` says whether the card had clearly left the guide since the card before. It is called *fresh* (always true for a shot by hand). When a card is not fresh and has the same printing as the row before, the row is marked ×2, "same as the one before". It is only a mark. The scan is kept and is dealt with in the add flow. An earlier version refused such cards and lost real ones.

The mark is not stored. The add flow works out repeats on its own.

### Sounds and visual cues

A sound is a list of notes: frequency in Hz, start and length in seconds (`lib/scanAudio.ts`). The volume of each note falls exponentially from the given value to 0.001 over its length.

| Sound | When | Wave | Volume | Notes |
|---|---|---|---|---|
| `capture` | a card was seen: move on | sine | 0.08 | 1500 at 0 for 0.04 |
| `good` | SURE | sine | 0.15 | 988 at 0 for 0.09; 1319 at 0.09 for 0.14 |
| `check` | MAYBE | triangle | 0.18 | 740 at 0 for 0.1; 740 at 0.16 for 0.1 |
| `bad` | anything else, or an error | sawtooth | 0.12 | 330 at 0 for 0.16; 247 at 0.16 for 0.16; 185 at 0.32 for 0.3 |

`capture` also flashes the guide white for 350 ms and vibrates 30 ms. `bad` vibrates 30, pause 60, 30 ms. Vibration is used only where the browser has it. Only the shot flashes the guide. Results are shown in the strip, so they are never confused with the card held now.

The strip shows the last 6 cards, newest on the left:

| Look | Meaning |
|---|---|
| Faded photo with a spinner | being read |
| Green line | SURE, and the printing is settled |
| Dashed orange line | a card, but MAYBE, or SURE with several same-art printings and no clear collector line |
| Thick red line | not recognised, or an error |
| ×2 on top | same printing as the row before, not fresh |

A SURE card with an unsettled printing therefore sounds "good" but looks "check".

Status texts: "Hold a card in the frame" (empty), "Hold still…" (moving, steady), "Checking…", "Got it: next card" once the shot was accepted. The guide's border turns orange while steady. Adding `?debug` to the address shows the motion value.

### Light, dark hint and lens

- The guide area is "too dark" when its mean grey stays under 55 (`DARK_LEVEL`) for 1500 ms (`DARK_MS`). The hint goes away with the first lighter sample. It reads "Too dark: tap the light" when there is a light, else "Too dark: more light helps". It is hidden while the light is on.
- The light button shows only if the camera track reports a `torch` capability. Turning it on changes the picture, so the detector waits for it to settle.
- Lens names are read after the camera is allowed, because browsers hide them before. Every video input is listed except those named front, user or facetime. "Back Ultra Wide Camera" becomes "Ultra Wide". The picker shows only with more than one lens. The choice is kept per device in `localStorage` (`fortmox.scan.lens`).

### iPhone workarounds, and why they exist

| Workaround | Reason given in the code or decisions |
|---|---|
| Page served over https on port 5174 with the app's own certificate authority, installed on the phone | Browsers give a page the camera only over https. A certificate accepted by hand works for about a minute on an iPhone, then requests are dropped. |
| Server certificate valid for 397 days | "The most iPhones accept" (`phoneCert.ts`). When the web server starts it is made again if one of the PC's addresses is missing from it or 30 days or less are left. The authority itself lasts 10 years. |
| Both JPEGs made at once and canvases set to size 0 | Safari has a fixed budget for canvas memory and frees dropped canvases late. After about 30 cards every picture failed. |
| Photo thumbnails released once the card's own picture is shown | About 0.5 MB each, and a deck is 100 cards. Photos of unrecognised cards and of errors stay in memory. |
| Sound switched on by the tap on Start or Continue | A phone plays sound only after a tap. |
| `playsInline muted autoPlay` on the video | Set in the code; no reason written down. |
| Page zoom pinned to 1 while the scanner is open | iOS zooms in on text fields under 16 px and keeps the zoom on the next page, which pushed the buttons off screen. |
| Time limits and one resend | Requests lost while Wi-Fi dozes. |
| The phone keeps a diary | Problems that only show on the phone can be read afterwards. |

The diary (`lib/phoneLog.ts`) holds up to 3000 lines in `localStorage` and sends them every 4 s while the scanner is open, with a 5 s limit. The server adds them to `data/scans/phone-log.txt`. One request may hold at most 200,000 characters. It includes the browser name, camera abilities, each check with score and time, each read with verdict, and errors.

---

## 2. Recognition on the PC

`CardRecognizer.recognize`, in order. At most 2 scans run at once; others wait. "Grow by g" means moving each side of the guide out by g times its width or height. Rectangles are rounded and clipped to the picture.

### Step 0: decode and look for a card

1. If the index is empty, answer `NO_INDEX`. The frame is not even decoded, but it is saved.
2. Decode to 8-bit BGR, turned upright by EXIF. Scale so the longer side is at most 1920 (area averaging, never up).
3. Corner model (`CardCorners.find`): stretch the whole frame to 640 x 640 without keeping its shape (plain bilinear, `INTER_LINEAR`, no smoothing first), RGB, divided by 255, channels first. No mean or deviation is applied. Take the candidate with the highest score. Its four corners are fractions of the frame.
4. It is a card when the score is at least 1.5 (`CARD_SCORE`). The score is a raw logit, not a probability.
5. No card and not forced: answer `NO_CARD`. Nothing is saved. No card but forced, which is what the phone always sends: go on without the corners.

The probe endpoint does only the decode and the corner model, on the small picture, and does not count towards the 2 scans. The full frame is scored again in the read, so the two scores can differ.

### Step 1: shortlist by fingerprint

6. Make up to three pictures: the guide area, the guide grown by 0.1, and, if a card was found, that card flattened to 320 x 448 (bilinear, black outside the frame). For the last one the corners are sorted by place: smallest x + y is top left, largest is bottom right, smallest y - x is top right, largest is bottom left.
7. Fingerprint them in one batch (`CardEmbedder`): resize to 320 wide x 448 high (`INTER_AREA`, shape not kept), RGB, divide by 255, subtract the mean and divide by the standard deviation per channel, channels first. The 256 numbers that come out are scaled to length 1.
8. For each picture take the 8 nearest index entries by dot product. Every entry is compared, and no lowest similarity is required. Join the lists and keep the highest similarity per entry. This gives at most 24 entries.
9. Look the entries up in `scryfall_card` and download missing reference pictures in parallel. Entries whose card is gone are dropped.

Similarity never decides a match. It is only the tie-break for equal scores.

### Step 2: check each candidate with SIFT

10. The searched area is the guide grown by 0.25. If the corner model found a card, the area is widened to include its corners plus 0.03 of the frame on each side. Scale it so the longer side is at most 1600 (area averaging, never up). In the example above the area is about 825 x 1152 pixels, so it is not scaled.
11. Resize the reference picture to 488 x 680 (area averaging). Make both pictures 8-bit grey and apply CLAHE (local contrast), clip limit 2.0, 8 x 8 tiles.
12. SIFT keypoints: the strongest 6000 from the photo and 2500 from a reference. Keypoints as strong as the last one kept are kept too, so there can be a few more. Descriptors are 128 floats, used as they come. All other SIFT settings are the library's defaults (see [below](#opencv-defaults-the-code-relies-on)). Fewer than 8 keypoints on either side means no match.
13. Match each reference keypoint to its two nearest in the photo with OpenCV's FLANN matcher (default settings, one search structure per photo and worker). Keep it when the nearest distance is under 0.8 of the second. These are plain L2 distances, not squared ones.
14. Fewer than 8 kept matches: score 0. Otherwise find a homography with RANSAC, tolerance 6.0 pixels in the scaled photo. The score is the number of matches that fit, called *inliers*. OpenCV counts them for the best RANSAC sample, then refines the homography on them without counting again.
15. Project the reference's corners into the photo. Score 0 unless they look like a card (`plausibleCard`): convex; area at least 2% of the searched area; opposite sides within a factor 2; average width / average height between 0.24 and 2.16 (0.72 divided and multiplied by 3). This stops an empty table from "matching" a plain land.
16. Sort by inliers, then similarity, both highest first. A candidate without a reference picture, or that failed a check above, stays in the list with score 0.

Several reference keypoints may match the same photo keypoint, and each counts. FLANN's search is approximate and its trees are built with random numbers, so the same frame can score slightly differently between runs. RANSAC itself starts from a fixed seed in OpenCV 4.9.0.

### Step 3: the verdict

`CardRecognizer.decide` uses only the sorted list:

- Best score under 50 (`MAYBE`): `NONE`, no winner. Up to 6 candidates with a score above 0 are still returned as "others".
- *Same card* means the same oracle id, or the same name when there is no oracle id.
- The same printing seen twice (its other face) is listed once.
- Other printings of the winning card with at least 0.7 of its score (`SAME_ART`) form the group "which printing?".
- Everything else with a score above 0 goes to "others", at most 6.
- `SURE` needs at least 100 inliers and at least 1.5 times the score of the best *different* card (`LEAD`). Otherwise `MAYBE`.

Example: 100 against another card's 70 is MAYBE, because 70 x 1.5 = 105. 200 against 40 is SURE.

### Step 4: only when not sure, read the name

17. Read all text in the guide area grown by 0.1 (not flattened). Details are below.
18. Keep lines with confidence of at least 0.5. Compare each with all card names, 3 names per line, then the best 4 names in total. Equal scores go in alphabetical order in the total. Within one line their order is not defined.
19. Take up to 40 printings per name, newest first (then set code and collector number), with their back faces, except entries already shortlisted. Check them exactly as in step 2. Their similarity is 0.
20. Sort everything again and decide again, with the names as a second opinion:
    - `MAYBE` becomes `SURE` when the winner's name (or flavour name) was read with a score of at least 0.9 and it leads by 1.5.
    - `NONE` becomes `MAYBE` when the best card has at least 25 inliers (`READ_MAYBE`), its name was read with at least 0.9, and it leads by 1.5.

If reading fails, for example because the text models cannot be downloaded, the scan goes on without it.

### Step 5: which printing, by collector line

Only when the group from step 3 has other printings (`CollectorLine`, `pickPrinting`).

21. Flatten the frame (the one of at most 1920) to 488 x 680 with the winner's corners from step 15 (bilinear). They follow the reference's own corner order, so a card on its side comes out upright.
22. For the whole flattened photo and each whole reference (resized to 488 x 680, area averaging): grey, as floats, minus itself blurred with sigma 3 (25 x 25 kernel), then blurred with sigma 0.8 (7 x 7 kernel). No CLAHE. This keeps the text strokes and removes light and colour.
23. Take the reference's rectangle x 4, y 622, 116 x 40. Slide it over the photo's rectangle x 0, y 614, 128 x 56 and take the highest normalised correlation (`TM_CCOEFF_NORMED`). That allows 4 px to the left and 8 px in the other directions.
24. The printing with the highest value becomes the winner, **even when the lead is small**. If it leads the next by at least 0.03 (`CLEAR_LEAD`), `printingRead` is true. A missing reference picture gets -1, so a printing can lead "clearly" because the other picture is missing.

The verdict does not change in this step. No text is read; the candidates' own pictures say what the corner should look like.

### Reading text

`TextReader`, with PaddleOCR's English models.

Finding lines:

1. Scale up if the shorter side is under 736, so it becomes 736. Never scale down. Round both sides to the nearest multiple of 32, at least 32 (bilinear).
2. Channels stay in OpenCV's order, **BGR**, divided by 255. The mean and deviation from the constants table are applied by position, so blue gets 0.485 and 0.229, green 0.456 and 0.224, red 0.406 and 0.225. Channels first.
3. The model gives a text probability per pixel. Keep pixels over 0.3, widen with a 2 x 2 block, find all outlines (those of holes too, `RETR_LIST`), and take the smallest rotated rectangle around each.
4. Drop it when its short side is under 3, or the mean probability inside is under 0.5.
5. Grow it on every side by `area x 1.6 / perimeter`. Drop it when the short side is then under 5.
6. Scale back to the picture. Keep the 40 largest by area.

Reading lines:

7. Cut each line out straight (bicubic, edge pixels repeated). Turn it 90 degrees counter-clockwise when its height is at least 1.5 times its width.
8. Sort by width / height and read 6 at a time. The batch's width is `48 x widest ratio`, rounded down, at least 8. Each line is resized to height 48 and width `48 x its ratio`, rounded up, but not over the batch's width (bilinear). BGR, scaled to -1..1, with 0 as padding on the right.
9. Decode greedily (CTC): take the likeliest class per step, drop a class that equals the step before, and drop class 0. A letter repeated after a class 0 step counts again. The alphabet is the model's own `character` metadata, with "nothing" before it and a space after it.
10. Confidence is the mean probability of the kept characters. Blank lines are dropped. Lines are returned top to bottom.

### Matching a line to a name

`CardNameMatch`. The names are those of every scannable card, plus flavour names. "A // B" can be found as A, as B and as a whole. Names are read from the database once per run of the backend.

- Both sides are reduced to a-z and 0-9, after removing accents and case. A letter without a plain base letter, such as "æ", is dropped. Lines under 5 characters after that are skipped, so a name of 4 characters is only found from a line with one extra character (score 0.8).
- An exact match scores 1. Then no other name is considered.
- Otherwise, edit distance (Levenshtein): allowed edits are `floor(0.2 x longer length)`, score `1 - edits / longer length`.
- Otherwise, a piece of a name: the line is at least 8 characters, at least 0.6 of the name, and contained in it. Score `0.8 x length / name length + 0.12`.

A piece that covers 80% or more of the name is already within the allowed edits. The piece rule therefore only gives scores from 0.60 to just under 0.76. Such pieces bring in candidates but never count as a second opinion, which needs 0.9.

### Back faces

The back of a double-faced printing has its own picture and its own index entry, right after the front. Its id is the printing's id with the first dash replaced by `~`. When the back wins, the answer is still the printing. The plain Magic card back is never indexed.

### Not handled

- A card lying upside down or sideways: SIFT accepts any rotation, but the fingerprint pictures are not turned, so the right card may miss the shortlist.
- Several cards in one frame: only the best corner candidate is used.
- Foil or etched is not detected.
- Tokens, emblems, art cards and Vanguard cards are not in the index.
- Language, condition and sleeve are not recognised. The sleeve tag is saved but changes nothing.

### Threads and caching

| What | How |
|---|---|
| Scans at once | 2 |
| Workers per check | half the processor cores (at least 1), from a pool of twice that size. Each has its own SIFT and matcher, because neither is safe to share. |
| Model threads | half the cores, "leaves the PC usable while the index builds" |
| Models | downloaded and opened at first use, kept open, shared by all requests. The first probe and the first unsure read wait for their download, while the phone's time limits (4 s and 12 s) run. |
| Reference keypoints | the 120 most recently used |
| Reference pictures | on disk in `data/images` for good |
| Index | whole index in memory; the search is split over the cores and one search runs at a time |

### Timings found in the code and README

These are comments, not tests: corner check about 50 ms; index search "a few milliseconds"; reading a card about 2 s; building the index "an hour or two" (the screen says "roughly an hour"). Each scan logs its time per step in the backend window. The stored `guess_ms` includes waiting for one of the 2 scan places, but not the upload.

### All recognition constants

| Name | Value | Where |
|---|---|---|
| `MAX_SIDE` (longer side of the frame) | 1920 | `CardRecognizer` |
| Default guide, when none is sent | 0.15, 0.15, 0.7, 0.7 | `Guide.CENTRE` |
| Guide growth: second picture and text / SIFT area | 0.1 / 0.25 | `CardRecognizer` |
| Margin around found corners | 0.03 of the frame | `CardRecognizer.union` |
| `QUERY_SIDE` (longer side of the searched area) | 1600 | `CardRecognizer` |
| `SHORTLIST_PER_CROP` | 8 | `CardRecognizer` |
| `SURE`, `MAYBE`, `READ_MAYBE` | 100, 50, 25 inliers | `CardRecognizer` |
| `LEAD`, `SAME_ART` | 1.5, 0.7 | `CardRecognizer` |
| `NAME_READ` | 0.9 | `CardRecognizer` |
| Names per line / in total / printings per name | 3 / 4 / 40 | `CardRecognizer` |
| Lowest confidence of a line | 0.5 | `CardRecognizer.byName` |
| Others returned | 6 | `CardRecognizer.decide` |
| `SCANS_AT_ONCE` | 2 | `CardRecognizer` |
| Corner input, `CARD_SCORE` | 640 x 640, 1.5 | `CardCorners` |
| Fingerprint input, length | 320 x 448, 256 | `CardEmbedder` |
| Mean (R, G, B) | 0.485, 0.456, 0.406 | `CardEmbedder` |
| Standard deviation (R, G, B) | 0.229, 0.224, 0.225 | `CardEmbedder` |
| Reference size | 488 x 680 | `SiftVerifier` |
| Keypoints: reference, photo | 2500, 6000 | `SiftVerifier` |
| CLAHE | 2.0, 8 x 8 | `SiftVerifier` |
| Ratio test, fewest matches | 0.8, 8 | `SiftVerifier` |
| RANSAC tolerance | 6.0 px | `SiftVerifier` |
| Card shape: area, sides, width / height | 0.02, 2, 0.24 to 2.16 | `CardRecognizer.plausibleCard` |
| Collector corner, `LEEWAY`, `CLEAR_LEAD` | 4, 622, 116 x 40; 8; 0.03 | `CollectorLine` |
| Collector blurs | sigma 3 and 0.8 | `CollectorLine` |
| Text finder: side, pixel, box, grow | 736, 0.3, 0.5, 1.6 | `TextReader` |
| Text finder: smallest side before / after growing | 3 / 5 px | `TextReader` |
| Text reader: height, lines, batch, turn | 48, 40, 6, 1.5 | `TextReader` |
| Names: `MIN_LEN`, `ALIKE`, `PIECE_LEN`, `PIECE_SHARE` | 5, 0.8, 8, 0.6 | `CardNameMatch` |
| Keypoint cache | 120 | `ReferenceImages` |

### OpenCV defaults the code relies on

The code does not name these. They were verified in the OpenCV 4.9.0 sources; paths are under `modules/`. Another library or version must match them, or the thresholds shift.

| What | Value | Verified in |
|---|---|---|
| SIFT layers per octave, contrast threshold, edge threshold, sigma | 3, 0.04, 10, 1.6. The contrast threshold is divided by the number of layers when it is applied. | `features2d/include/opencv2/features2d.hpp` |
| SIFT `enable_precise_upscale` | false in `SIFT::create`. The code marks "false" as deprecated because it shifts positions slightly, so a port may find it on. | `features2d.hpp`, `features2d/src/sift.dispatch.cpp` |
| SIFT start | the picture is first doubled in size (first octave -1) | `features2d/src/sift.dispatch.cpp` |
| SIFT descriptor | 128 values, 32-bit float | `features2d/src/sift.dispatch.cpp` |
| Keypoint limit | strongest first, ties with the last one kept | `features2d/src/keypoint.cpp` |
| FLANN matcher | 4 randomised k-d trees, 32 checks, eps 0 | `flann/include/opencv2/flann/miniflann.hpp`; used by `FlannBasedMatcher` in `features2d.hpp` |
| FLANN distance | square root of the squared L2 distance | `features2d/src/matchers.cpp` |
| `findHomography` | at most 2000 iterations, confidence 0.995 | `calib3d/include/opencv2/calib3d.hpp` |
| Homography inliers | distance in the photo of 6.0 px or less, one way only (reference to photo) | `calib3d/src/fundam.cpp`, `calib3d/src/ptsetreg.cpp` |
| Homography refinement | on the inliers, least squares and then up to 10 Levenberg-Marquardt steps | `calib3d/src/fundam.cpp` |
| CLAHE clip limit | whole counts per tile: `int(2.0 x tile pixels / 256)`, at least 1. A picture that does not divide by 8 is padded by reflection. | `imgproc/src/clahe.cpp` |
| Grey | 0.299 R + 0.587 G + 0.114 B | `imgproc/src/color.simd_helpers.hpp` |
| `INTER_AREA` | true area averaging only when neither side grows; otherwise a kind of bilinear | `imgproc/src/resize.cpp` |
| Blur kernel for float pictures | `round(sigma x 8 + 1)`, made odd: 25 for sigma 3, 7 for sigma 0.8. Edges are reflected (`BORDER_REFLECT_101`). | `imgproc/src/smooth.dispatch.cpp`, `core/include/opencv2/core/base.hpp` |
| `resize` and `warpPerspective` | bilinear, when nothing else is given | `imgproc/include/opencv2/imgproc.hpp` |
| EXIF rotation on decode | applied | `imgcodecs/include/opencv2/imgcodecs.hpp`, `imgcodecs/src/loadsave.cpp` |

Flattening always maps the corners to (0, 0), (width, 0), (width, height) and (0, height), not to width - 1 and height - 1 (`OpenCv.flatten`).

---

## 3. The models

Downloaded on first use to `data/models/<folder>` (`ModelFiles`). A new download is checked against its SHA-256 and refused if it differs. A file that is already there is not checked again. Licences are as stated in the code.

| Model | Folder | Source | Licence | Size (README) |
|---|---|---|---|---|
| Card fingerprint | `card-embedding` | Hugging Face `dhvazquez/mtg_card_identification_embeddings`, `20260521-044732/onnx/` | MIT | 30 MB |
| Card corners | `card-corners` | Hugging Face `dhvazquez/mtg_card_pose_estimation`, `exports/` | MIT | 30 MB |
| Text finder and reader | `text-reader` | Hugging Face `SWHL/RapidOCR`, PaddleOCR PP-OCRv3 English as ONNX | Apache 2.0 | 11 MB together |

| File | SHA-256 |
|---|---|
| `mtg_embed_fp32.onnx` | `fa092cdc8a25b0f3b80ee0ec0580fc9b4e0dc03bb49f9b7ffa43b83b88672ed2` |
| `mtg_embed_fp32.onnx.data` | `359a8f5933645fd00b992d0cc2d22cfad51e67705e95084d066b36231c0ae219` |
| `mtg_4kp_s_r4b.onnx` | `3d33788e992e4882e37b1d2307994942552413092fdebaf998728cdbda4b5a99` |
| `mtg_4kp_s_r4b.onnx.data` | `8977c772c498a74eeed131322efe13d9ce9bfde4a3bfa5242ba583615f2a3a22` |
| `en_PP-OCRv3_det_infer.onnx` (in `PP-OCRv4/`) | `f139598bc2af4e4b6fe98dec11574e30edfdd91fc94ac1425c18ace3bd5a866b` |
| `en_PP-OCRv3_rec_infer.onnx` (in `PP-OCRv3/`) | `ef7abd8bd3629ae57ea2c28b425c1bd258a871b93fd2fe7c433946ade9b5d9ea` |

The `.onnx.data` files hold the weights and must stay next to their `.onnx` file.

| Model | Input as used | Output as used |
|---|---|---|
| Fingerprint | `input`, float, `[n, 3, 448, 320]` | output 0: `[n, 256]` |
| Corners | `image`, float, `[1, 3, 640, 640]` | output 0: scores `[1, N]`; output 2: corners `[1, N, 4, 2]` as fractions. Output 1 is not used. |
| Text finder | first input, float, `[1, 3, H, W]` | output 0: `[1, 1, H, W]` |
| Text reader | first input, float, `[n, 3, 48, W]` | output 0: `[n, steps, classes]` |

---

## 4. The fingerprint index

File: `data/scan-index/mtg_embed_fp32-20260521.bin`. The name is `ModelFiles.MODEL_VERSION`, so a new version starts a new file. The old file is not removed.

There is no header, count or checksum. The file is a row of records of 1060 bytes:

| Offset | Bytes | Content |
|---|---|---|
| 0 | 36 | index id, ASCII: the Scryfall printing id, or that id with `~` in place of the first dash (byte 8) for a back face |
| 36 | 1024 | 256 floats, 32-bit, little-endian, scaled to length 1 |

On load, a last record that is not whole is cut off the file, and for a repeated id the first record counts. About 105,000 pictures give about 110 MB.

**What is indexed** (`ReferenceCards.SCANNABLE`): the whole JPEG picture (`image_jpeg`: Scryfall's `jpeg`, called `normal` before 2027, never the WebP the app shows), prepared as in step 7, of printings that are not digital, have such a picture and do not have the layout `token`, `double_faced_token`, `emblem`, `art_series` or `vanguard`. Plus the back picture where there is one.

**Order**: printings you own or bought first, then newest release first, set code, collector number, front before back.

**Building** (`IndexBuilder`):

- Off until *Build index* is pressed. The choice is stored in the app state as `scan.index.enabled`. Once on, it starts with the backend and again after the product table is rebuilt, and adds what is missing.
- 16 pictures at a time, 6 downloads at once, on one low-priority thread. A picture is tried 3 times, with 1, 2 and 3 s of waiting after each failure.
- Pictures are used and forgotten. They are not saved to `data/images`.
- Records go to disk before memory. A stop at any moment loses at most the current 16.
- It pauses while a scan or probe was made in the last 4 s, looking again every 0.5 s.
- Pictures that failed are only tried again at the next run.
- Pause stops after the current 16 and stays off over a restart.

**What does not trigger a rebuild**: a changed Scryfall picture for an id that is already there (the check in step 2 does use the new picture, because its address changes), and printings that disappear from Scryfall's data. The latter stay in the file, can take a place in the shortlist, and are then dropped.

A card that is not indexed yet cannot come from the fingerprint. It can still be found if its name is read.

The reference pictures for the check in step 2 and the collector line are the same JPEGs. They are fetched when first needed and kept in `data/images` (`ImageCache`).

---

## 5. Sessions, photos and files

### Sessions

A session is one sitting, usually one deck (`scan_session`: id, name, started_at, ended_at). At most one is open.

- Starting a session ends the open one. A blank name becomes, for example, "Scan session 5 Dec 20:15".
- A kept scan joins the open session. If none is open, one is started. This happens when the read *finishes*, not when the picture was taken.
- *End session* in the scanner stops the camera and returns to the Scan page with a link to add the cards. The back arrow leaves the session open.
- Deleting a session sets its waiting scans to `skipped` and removes them from the session. Cards already added stay, and so do all photos. "Earlier" stands for scans without a session.
- The API can rename a session, but no screen does.

### What happens to one frame

1. The probe picture is never saved.
2. The full frame is recognised first and saved after that. If recognition fails with an error, the frame is lost.
3. `NO_CARD`: not saved.
4. Otherwise (`SURE`, `MAYBE`, `NONE` and `NO_INDEX`) it is saved, put on the list as `pending`, and joined to the session.
5. The guess is stored: guide, printing, inliers and time. The verdict, similarity, candidates and collector result are not.
6. If there is a winner and no label yet, the winner becomes the label, unconfirmed, with the default finish.

The default finish (`ScanTags.defaultFinish`) is normal when the printing comes in normal or Scryfall does not say. Otherwise it is the first finish in Scryfall's list, so a foil-only card starts as foil.

A frame with the same SHA-256 as a stored one is not saved or listed again. Its guess is overwritten, and its label is only filled if it had none.

### States of `scan_photo.import_state`

| State | Meaning | Comes from |
|---|---|---|
| empty | not on the list | a photo uploaded through the API, or a scan from before the list existed |
| `pending` | waiting on Add scanned cards | a kept live scan |
| `added` | in the collection; `collection_item_id` is set | accept |
| `skipped` | off the list, photo kept | removed, skipped as owned, removed as repeat, or its session was deleted |

There is no way back from `added` or `skipped`.

`confirmed` becomes 1 only when the user changes the card or the finish. Adding a card without changing it leaves `confirmed` at 0.

### The other columns

| Column | Content |
|---|---|
| `file` | path under `data/scans`, unique |
| `sha256` | unique, so the same photo is stored once |
| `content_type`, `bytes`, `original_name` | as uploaded; live frames are named `live.jpg` |
| `taken_at` | when it was stored, not when the picture was taken |
| `printing_id`, `finish`, `id_product` | the label. The scanner never fills `id_product`. |
| `sleeve` | `none`, `single` or `double`, from Settings > Scanner, per device |
| `lighting`, `notes` | free text, at most 64 and 1000 characters; no screen fills them |
| `source` | `live` or `photo` |
| `guide`, `guess_printing_id`, `guess_inliers`, `guess_ms` | from recognition |
| `session_id` | the session, or empty |

`printing_id` and `id_product` have no foreign key on purpose (`session_id` has one). The product and card tables are rebuilt, and a label must survive that (V15).

### Files

```
data/scans/
  2026-12-20/00042-ab12cd34.jpg    day (PC's time zone) / next id (5 digits) - first 8 of SHA-256 . type
  labels.jsonl                     one line per photo, oldest first
  phone-log.txt                    the phone's diary
```

`labels.jsonl` is written again in full after every save, guess, label change or delete, through a temporary file. A live scan rewrites it two or three times. The database is the source of truth. Fields, in this order: `file`, `takenAt`, `sha256`, `printingId`, `idProduct`, `name`, `setCode`, `collectorNumber`, `finish`, `sleeve`, `lighting`, `notes`, `source`, `confirmed`; then `guide` if there is one; then for live scans `guessPrintingId`, `guessInliers`, `guessMs`.

```json
{"file":"2026-12-20/00042-ab12cd34.jpg","takenAt":"2026-12-20T19:00:00Z","sha256":"ab12cd34…","printingId":"1111…","idProduct":null,"name":"Example Card","setCode":"abc","collectorNumber":"12","finish":"nonfoil","sleeve":"none","lighting":null,"notes":null,"source":"live","confirmed":false,"guide":"0.2453,0.2699,0.5093,0.4002","guessPrintingId":"1111…","guessInliers":240,"guessMs":1800}
```

The import state and the session are not in this file. Photos, waiting scans and sessions are not in the backup.

---

## 6. Add scanned cards

`ScanAddPage`, address `/scan/add`. It has five numbered steps that can be opened in any order. Card and finish changes are saved at once. Everything else is only kept on the page and sent with the final *Add*, so leaving the page forgets it. Changing which sessions are picked also forgets it.

### Step 1: Scans

Pick one or more sessions that still have waiting scans. "Earlier scans" come first, then the oldest session. The start choice is the one in the address (`?sessions=3,5`), else the first in the list. A session can be deleted here, with a second tap to confirm.

### Step 2: Fix

**Not recognised**: scans with a problem.

| Problem | When |
|---|---|
| "Pick the card" | no printing |
| "Not sold on Cardmarket, can't be added" | there is a printing, but no listing for that finish |

The photo is shown with a card search (`ScanPicker`: starts with the current card's name if there is one, from 2 letters, up to 24 results, only cards that have a Cardmarket listing linked to a printing). Picking a card saves the printing with an empty finish, so the default finish applies, and sets `confirmed`. Scans left here stay waiting.

**Scanned twice in a row** (`findRepeats`): neighbouring scans of the same printing in the same session, by photo id. The finish does not matter, and an unrecognised scan in between ends the run. The default is *Keep 1*, the first one. For cards that may be in a deck any number of times it is *Keep all*: the type line starts with "Basic", or the text says "A deck can have any number of cards named". Repeats are found before owned cards are looked at.

### Step 3: Finishes

All cards without a problem, minus removed repeats. The choices are the printing's own finishes in the order Normal, Foil, Etched; if unknown, Normal and Foil. "Wrong card?" opens the same search, a link to the photo, and "Remove this scan".

### Step 4: Already owned

Cards are grouped by listing and foil or not. "Owned" counts copies of the same *printing* that are foil or not foil, through any listing. Copies from orders marked refunded or never received do not count. Etched counts as foil here.

| Choice | Effect |
|---|---|
| Skip | none are added |
| Add N new (only if more were scanned than are owned) | the first N scans are added, where N = scanned - owned |
| Add again / Add all | all are added |

The default is "Add N new" when N is above 0, else "Skip". "Skip all" and "Add all again" set every group at once. Example: scanned 3, own 2, so 1 is added and 2 are skipped.

### Step 5: Deck & add

*Also save these as a deck* is off at first. When ticked:

- New deck: named after the session if exactly one is picked, else "Scanned deck <date>". Format Commander. Or pick an existing deck.
- For Commander and Duel Commander, one or more commanders can be picked. Without typing, only cards that can be one are offered: "Legendary" and "Creature" on the front face's type line, or text with "can be your commander". Typing finds any scanned card. At most 12 are shown.
- Skipped cards go into the deck too. Removed repeats do not, and neither do scans with a problem, including cards that Cardmarket does not sell.

### The accept request

`POST /api/scans/to-add/accept`:

```json
{ "add": [1, 3], "skip": [5], "remove": [4],
  "deck": { "newName": "Example deck", "format": "commander", "commanders": [1] } }
```

For an existing deck, `deck` holds `deckId` and `commanders`. The answer is `added`, `skipped` (skip and remove together), `notAdded` (ids), `deckId` and `deckCards`.

`ScanImport.accept` does all of it in one transaction:

1. The same id in both `add` and `skip`, or in `remove` and one of those, is refused (400).
2. The cards for the deck are read before any state changes.
3. Each `add` scan that is still pending and has no problem becomes its own collection row: quantity 1, note "Scanned", condition EX, today's date, no price, no language. Its state becomes `added`. Others are reported in `notAdded`.
4. `skip` and `remove` become `skipped`.
5. The deck is created if needed, and each pending `add` and `skip` scan with a card is added to it with its finish, on the commander or main board. The server does this even for an `add` scan that ends up in `notAdded` because it has no listing; the page never sends such scans. Equal cards join in one row.

If the deck fails, nothing is added.

### From printing and finish to a Cardmarket listing

`Printings.listings`, shared with the deck page. Take the listings that are Magic, belong to the printing (exactly, or only through borrowed art when the listing has no exact printing), and whose finish is either not fixed or the wanted one. Choose by these rules, in order:

1. a listing made for only that finish;
2. a listing that is exactly this printing, before one that only borrows its art;
3. one that has ever had a price in that finish (etched counts as foil);
4. a plain foil before a special foil;
5. visible before hidden;
6. the lowest product id.

The collection stores the listing and foil yes or no. "Etched" itself is only kept through the listing and on the scan.

### What the add flow does not show

A card that was read as MAYBE, or whose printing was not settled, looks like any other card here. The step "Not recognised" lists only scans without a card or listing. The other candidates were sent to the phone but are not stored and not shown, and the search opens without suggestions. The only warning is the dashed line and the two beeps while scanning.

---

## 7. Memory, processor and disk

Sizes marked * are worked out from the constants, not measured.

| Need | Size |
|---|---|
| Index in memory | about 108 MB of floats* for 105,000 entries, plus ids. While building, the array grows by half, so for a moment both old and new exist. |
| Index on disk | about 110 MB |
| Reference keypoints | up to 2500 x 128 floats = 1.28 MB each*, so up to about 154 MB for 120, outside the Java heap |
| Photo keypoints | up to 6000 x 128 floats = 3 MB per scan*, plus a search structure per worker |
| Models on disk | about 71 MB; all four are held open once used |
| Reference pictures | every candidate ever checked stays in `data/images`: up to 24 per scan, and up to 160 printings (plus backs) more when the name is read |
| Photos | about 0.5 MB per scan, never cleaned up |
| Processor | half the cores for model work, and half per scan for SIFT |

Much native memory is only released when Java's garbage collector gets to it. The OpenCV package brings its native library for Windows, Linux and macOS (comment in `OpenCv`).

---

## 8. How sure we are that it works

Measured on the owner's own photos. These numbers are in comments and the decision notes. The measurements themselves are not in the repository.

| Claim | Basis |
|---|---|
| Keypoint matching found 9 of 9 cards, reading text alone 6 of 9 | phone photos |
| Right cards scored 160 to 600 and wrong ones mostly under 60; one wrong card scored 177 | real scans, with 2500 reference keypoints |
| 1000 reference keypoints were too few in dim light: right cards scored 16 to 29 | the same |
| Frames with a card had corner scores of 1.9 to 6.9, empty ones at most 0.9. A small card far away scored under 0. | first scanning sessions |
| The collector line picked the right printing 9 of 9 times | first real scans with competing reprints |
| Hard frames failed because the right card was ranked 18th to 1,400th by fingerprint | which is why names are read |

These are small samples. Not measured, or not written down:

- the share of right, doubtful and wrong answers over a large set of cards;
- the values 0.7, 1.5, 0.9, 25, 0.03 and the detector values, for which only single examples or no reason are given;
- the effect of sleeves, foils and light, although sleeve is tagged for that purpose;
- old frames without a collector line, where the same corner is compared anyway;
- cards in other languages;
- any phone other than those used while building it.

The lead rule only helps when the right card was also checked. If it was not on the list, a wrong card with 100 or more inliers is reported as SURE.

Not covered by tests: the camera component, the scanner page and its resend, sounds, the phone diary's sending, the certificate code, all four models with their pre- and postprocessing, SIFT matching, the whole `recognize` chain, the collector line on real photos, index building, resuming and pausing, and scan saving with a real recognition result.

---

## Where it is in the code

Backend, `scans`:

- `web/ScanController`: all addresses under `/api/scans`.
- `LiveScanService`: one live frame, from recognition to stored label.
- `ScanService`: photo files, `labels.jsonl`. `ScanRepository`: SQL for `scan_photo`.
- `ScanSessions`: sessions. `ScanTags`: cleaning of tags, default finish, file types.
- `ScanImport`: the waiting list and the accept request.

Backend, `scans/recognition`:

- `CardRecognizer`: the whole algorithm and most thresholds.
- `CardCorners`, `CardEmbedder`, `TextReader`: the models with their pre- and postprocessing.
- `SiftVerifier`: keypoints, matching, RANSAC. `CollectorLine`: telling printings apart.
- `CardNameMatch`: text to card names.
- `EmbeddingIndex`: index file and search. `IndexBuilder`: background build.
- `ReferenceCards`: which cards can be recognised. `ReferenceImages`: pictures and keypoint cache.
- `ModelFiles`: downloads and checksums. `Onnx`, `OpenCv`: library setup and image helpers.

Other backend: `decks/Printings.listings` (printing to listing), `images/ImageCache`. Migrations: V15 (photos), V16 (live guess), V20 (waiting list), V29 (sessions), V33 (condition and date of scanned copies).

Frontend:

- `components/scan/Camera.tsx`: camera, capture loop, viewfinder. `ScanStrip.tsx`: last cards.
- `pages/LiveScanPage.tsx`: background reads, resend, repeat mark, page zoom.
- `lib/liveScan.ts`: guide geometry and `SteadyDetector`. `lib/camera.ts`: constraints, light, lenses, dark hint.
- `lib/canvas.ts`, `lib/scanAudio.ts`, `lib/phoneLog.ts`: pictures, sounds, diary.
- `pages/ScanPage.tsx`: sessions. `pages/ScannerSettingsPage.tsx`: index, sleeve tag, certificate help.
- `pages/ScanAddPage.tsx` with `components/scan/SessionPicker`, `ScanRows`, `OwnedScans`, `DeckOptions`: the add flow.
- `lib/scanImport.ts`: every decision and default of the add flow. `lib/scanLabel.ts`: tags of a photo.
- `components/ScanPicker.tsx`: card search. `components/scan/IndexStatus.tsx`, `TrustHelp.tsx`: index state, certificate steps.
- `frontend/phoneCert.ts`, `vite.config.ts`: certificates and the https address.

## Tests that pin this behaviour

- `CardRecognizerTest`: verdicts, lead, same-art group, other face, card shape, all name rules, back face ids.
- `CardNameMatchTest`: missing spaces, misread letters, pieces, either face, the 0.8 edge.
- `CollectorLineTest`: picks the right one of three drawn cards, shifted, darker and with grain.
- `EmbeddingIndexTest`: nearest entries, repeated ids, a half-written last record.
- `LiveScanServiceTest`: reading the guide.
- `ScanApiTest`: saving, same photo twice, labels, `labels.jsonl`, delete, and a live frame without an index.
- `ScanListApiTest`: sessions, waiting list, refusals, phone log.
- `ScanSessionsTest`: one open session, joining, ending, deleting.
- `ScanImportTest`: choice of listing, owned copies, accept, decks, repeats.
- `ScanTagsTest`: file types, default finish, cleaning.
- `lib/liveScan.test.ts`: guide geometry, `SteadyDetector`, finishes.
- `lib/camera.test.ts`: dark hint, lens names.
- `lib/scanImport.test.ts`: defaults for owned cards, sessions, repeats, commander choices.
- `pages/scans.test.tsx`: Scan page and the add flow, including the exact accept request.
