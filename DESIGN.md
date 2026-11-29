# Fieldnote design system

Review draft · 26 November 2026

Fieldnote helps someone recognize a pattern in an ordinary day and decide whether it matters to them. Give the observation room, keep the supporting moments within reach, and make it easy to leave. A person should be able to read a finding aloud in one sentence and point to what it came from.

[Visual standards index](design/system/standards/README.md) · [Phone-scale specimen](design/system/black-study.png) · [Primary visual reference](https://dribbble.com/shots/24229066-Selfcare-App-UI)

## Identity and signature

Use the Fieldnote wordmark in DM Sans Bold. Allow at least one F cap height of clear space on all sides and an 88 dp minimum digital width. Use dark ink on accent fields and paper on black. Momo can accompany an observation or respond to a deliberate tap. The wordmark identifies the product independently. Use the original lilac silhouette and full face at 48 dp or larger. Use the resting pose alongside an observation, the nod after a correction, and the wink for a deliberate tap. The title row has no permanent companion slot. The identity sheet presents these as proposed production values.

## Visual direction

Start with near-black edge to edge. Let the page heading, section labels and history plot sit directly on the canvas. Put the most useful two findings in a bright two-track deck. Each tile has a short title at the upper left, a source count at the lower left and a circular action at the lower right. A quiet contour or radial drawing gives each collection a recognizable cover. Keep the drawing in the space between title and controls. Use measured runs of the matching intervals when the input supports it. Reserve the lightest large surface for the selected evidence.

The Ronas home composition places a charcoal input below a greeting, colorful collection covers above a quieter list, and small circular actions on the same baseline. Its history uses a row of capped vertical marks on open black. Fieldnote adapts those two compositions for cross-source findings and duration comparisons. A cap identifies a source or selection. Its height represents an actual duration. The example capacities, dates and controls are for design review.

## Color

| Role | Value | Placement |
| --- | --- | --- |
| Canvas | #090909 | Continuous reading ground, including around charts |
| Recessed | #151515 | Navigation |
| Surface | #242424 | Search, grouped controls and supporting evidence |
| Primary text / paper | #FAF9F5 | Text on black and the selected evidence surface |
| Secondary text | #B9BAB6 | Timestamps, units and provenance |
| Dark ink | #161619 | Text and glyphs on paper or a bright fill |
| Periwinkle | #A6AEFF | Phone source and selected phone datum |
| Mint | #88DCBA | Movement source |
| Apricot | #FFCD90 | Place source |
| Health | #9EDDE3 | Health source and pulse glyph |
| Companion lilac | #B5A1ED | Momo only |
| Rhythm cover | #BEB5FC | Topic cover |
| Control edge | #828282 | Essential neutral boundary |
| Neutral chart / selected chart | #68687B / #838ABF | Daily duration |
| Peony | #FFA2CD | Secondary collection cover |
| Error / focus | #FFB7A8 / #D7DCFF | Labeled recovery message / offset focus ring |

Distinguish a collection cover from a source badge. The cover identifies a topic. A small glyph, its stable source color and adjacent text identify a record. Use neutral bars for comparable values from the same source. Draw selection with a symbol and a higher-contrast cap. Decorative rules may be subtle; an essential control boundary must remain discernible. The warm stone outside the two specimens is the presentation mount.

## Typography

Use DM Sans throughout, with a 700-weight heading, 650-weight card title, and regular supporting text. Its round counters carry across headings and small numerical labels. Use normal letter spacing and sentence case. Align time columns with tabular numerals where supported. Formats follow the user’s locale and clock preference.

| Role | Size / line height in sp | Weight | Usage |
| --- | --- | --- | --- |
| Display | 36 / 40 | 700 | One short finding or prompt |
| Section | 24 / 30 | 600 | Major group |
| Card title | 20 / 26 | 650 | Named observation |
| Body | 16 / 24 | 400 | Explanation or response |
| Action | 15 / 20 | 600 | Verb-led control |
| Metadata | 13 / 18 | 500 | Source, date, units |
| Featured number | 44 / 48 | 600 | A selected time or meaningful quantity |

Wrap at a natural phrase. Give body copy a practical maximum of about 60 characters per line on wide layouts. At large font sizes, move trailing values or buttons below their label and grow the container. Use the platform sans fallback when a script lacks coverage.

## Space, shape and layout

Use a 4 dp grid. Inside a label/value pair use 4 dp, between related controls 8 dp, between rows 12–16 dp, inside reading cards 16–20 dp, and between major groups 24–32 dp. A phone begins with 20 dp gutters. A compact device can use 16 dp. Center the reading column at a maximum of 640 dp. An expanded layout may place evidence beside its finding when both columns have at least 320 dp after padding. Reading order stays finding → evidence → action.

Use continuous corners with a gradual transition into the straight edge, matching the soft shoulders of iOS surfaces. At a 380 dp canvas use 22 dp for collection covers and the selected evidence card, 17 dp for supporting rows, and a straight upper edge for the full-width tab bar. Inset items follow the outer curve with a smaller radius. Circles are reserved for source medallions, chart caps and standalone icon actions. A 32 dp visible action gets a 48 dp hit area. Pills identify discrete choices, tags and short actions. Round chart intervals only enough to preserve their start and end. Use tonal separation or an outline on inline surfaces. Reserve elevation for a floating sheet or overlay. Inset groups share one container instead of accumulating nested card borders.

## iOS-first composition on Android

Design the compact portrait composition first. Use a large, leading-aligned title for a destination, a compact back affordance for detail, and continuous corners on inset surfaces. Preserve the selected tab when opening its details. Keep tab positions stable across views.

In the reference-sized study the bar has a thin top separator, a 48 dp icon row and a lower safe area. Each quarter of the row is a touch target. Center each glyph and its specimen caption at (index + 0.5) × bar width / 4. Captions appear outside the bar on design sheets. The icons share an 18–20 dp optical footprint. The active glyph fills white and the other three use a muted outline. Use content descriptions, selected semantics and accessible destination names for icon-only navigation. The home indicator in the specimen represents system chrome. Android implementation should use actual navigation insets and let the OS draw its gesture indicator. Respect system back, font scale, screen readers and reduced motion.

Center button labels in both axes. Size the visible control to the measured label or icon–label group plus 16 dp on each side. Keep 12 dp between choices and 16 dp between button specimens to accommodate an external 2 dp focus ring with 2 dp clearance. Use the same control geometry across states and keep the interactive region at least 48 dp high.

Paired field specimens share equal tracks, one gutter, a common input top and 52 dp height. Keep 16 dp of horizontal padding and a fixed optical baseline for the field format. Center a representative mixed-case line for prose and a numeric line for times; preserve that baseline while typing. Anchor supporting text 8 dp below the field. Keep trailing times flush with the content edge and center chart labels on their data marks.

## Component contracts

| Component | Anatomy and behavior |
| --- | --- |
| Observation | Optional user goal, dated finding, qualifying count over comparable days, linked instances and an evidence action. Show the period and sample count where they change interpretation. A compound claim needs evidence for each part. |
| Day strip | Time axis, named source lanes, observed intervals, selected cursor, readable summary. Keep the same scale across lanes. Clip intervals to the visible window. For an individual time, use a point. For a duration, use a bar. |
| Comparison | State what was aligned, show dates and units, share the scale, and identify available coverage. Keep denominators visible. Use a list for a handful of exact values. |
| Evidence row | Human-readable source, local time or range, and what happened. Open details in place or in a sheet. Restoring the previous selection allows easy comparison. |
| Source status | Name, latest observation, coverage and action if needed. Distinguish paused collection, missing permission, delayed sync and no events. A person can learn what a source contributes before connecting it. |
| Companion callout | Small optional figure, one observation, optional action and dismissal. Place the callout beside the content it refers to. Preserve text as selectable, scalable UI. Its message should make sense when illustration is hidden. |
| Buttons and chips | Primary action has the highest contrast. Secondary actions have a neutral fill. A selected filter gains a check and a fill. An unavailable action has a nearby reason when the person can resolve it. |
| Inputs | Persistent visible label, helper text when needed, value and inline error. Reserve space for multiline entry. Keep focus visible and retain entries when validation fails. Sliders have a readable current value and an accessible step alternative. |
| Navigation and sheets | Use four evenly spaced icon tabs on one flush charcoal bar. Pair each outline with a filled selected variant. The review destinations are Day, Patterns, Ask and You. Expose each name and selected state to assistive technology. Keep transient tasks in a sheet with a heading and explicit close control. Back restores the initiating element and scroll position. |
| Notices and undo | A temporary confirmation may offer undo. An actionable problem persists with a recovery action. A dismissed suggestion retains its promised scope. |

## Information graphics, illustration and voice

Prefer directly labeled intervals and small multiples when explaining events across sources. A line suits a sampled measure over time. Show units, coverage and local times. Break the line across missing periods. For overlapping events, stack lanes or disclose grouped events in a list. Preserve date boundaries, including overnight activity. Provide a text list for every meaningful chart selection.

Contour lines on the phone-break collection suggest overlapping intervals; the radial illustration identifies a recurring journey. Keep these motifs faint behind black text. Use a single expressive silhouette, a limited palette, and simple eyes when a character serves the interaction. Keep data marks geometrically precise. Use the locally bundled Phosphor Regular and Fill vectors on a 24 dp grid. Patterns uses a custom rounded compass needle in both weights. Keep the same asset and optical scale in the phone preview and icon specimens. Pair unfamiliar symbols with text.

Lead with what happened. Then describe a relationship and offer a way to inspect it. “Your walk and the start of that phone break overlap” is a claim the timeline can support. An emotional interpretation needs the person’s own account. Use ordinary source names such as “Phone activity” and “Places.” A short, literal sentence is appropriate for a sensitive moment or an interruption.

## States and motion

| State | Treatment |
| --- | --- |
| Pressed / focused | Brief darkening or compression on press. Draw an offset, high-contrast 2 dp ring for keyboard or switch focus. |
| Loading | Keep existing evidence readable during refresh. For a first load, reserve the expected space and state the operation if it takes a perceptible time. |
| First use / sparse | Explain what can appear and the smallest useful next step. With one observed day, show that day. Repeated-pattern claims require adequate comparable observations. |
| Partial / stale | Label the affected source and its last covered period. Preserve known intervals. |
| Error / offline | Keep local history accessible. State what failed, which data is available, and how to retry. |
| Success / dismissal | Acknowledge once; return focus to the current task. Offer undo where the operation supports it. |

Use 110 ms for touch feedback, 190 ms for a small callout arrival and about 320 ms for revealing corresponding evidence. Use ease-out on entry, a shorter ease-in on exit, and continuous movement while scrubbing. A changed selection interrupts from the current position. Stop looping motion when offscreen. Reduced motion uses a stable pose, immediate selection and a readable state label. Give long text sufficient reading time.

## Review and implementation checks

Target at least 4.5:1 contrast for ordinary text, 3:1 for large text and meaningful control or chart boundaries, and a minimum 48 × 48 dp interactive area. Verify chosen pairs on their actual backgrounds. Distinguish source, selection and status with text or shape as well as color. Screen readers should encounter an observation, its period and its evidence action in that order. A chart offers discrete traversal and a summary of the selected value. Test at 320 dp width, 200% font size, dark theme, reduced motion, and with long translated labels. The phone-scale compositions are static specimens; these product checks belong to the view prototypes.

For Kotlin, expose named color, type, space, radius and motion roles through the theme. Components accept data and actions, with stable IDs for observations and selections. Keep calendar formatting, evidence availability, loading and recovery in the component contract. Review the palette, type pairing and evidence density in these boards before committing to navigation or composing individual views.





## Evidence and navigation contracts

[Sample week used in the visual standards](design/system/sample-week.csv).

A finding stores its ID, optional user goal, definition, source coverage, period, qualifying dates, comparable dates, and the contributing intervals per instance. A comparable day has complete coverage of the sources required for that particular claim. For this design study show repeated patterns from three comparable days and at least two qualifying days. This is a proposed display threshold, not a statistical confidence test. Show one-day observations directly. Longer chart bars mean longer durations. A duration has no inherent wellbeing score.

The fixture covers 16–22 November 2026. Its break is the longest observed gap between foreground phone sessions that day. Match when break start falls within the half-open walking interval. The dates that qualify are 16, 19 and 22 November. The second tile counts the two days whose longest break lasted at least 50 minutes. Thursday’s excerpt displays phone sessions from 17:00 to 17:20 and 18:05 to 18:15. The blank space between them is the measured break. For this illustrative excerpt Places coverage ended at noon. A hatched lane means unknown. A covered lane with zero observed events is empty and labeled “No events.”

| Entry | Selected tab | Back label and restoration |
| --- | --- | --- |
| Day finding tile → finding | Day | Your day; restore the same tile and scroll |
| Patterns library → same finding ID | Patterns | Patterns; restore selected row and scroll |
| Match row → day strip | Inherit origin | Finding title; restore selected date and row |
| Ask about today | Ask | Start a draft scoped to the displayed date; Back returns to Day and the initiating field |
| Ask tab | Ask | Restore current conversation without preselecting a date |
| You → source | You | You; restore source row |

Toolbar back, Android system back and predictive-back completion pop the same entry. Cancelling a predictive gesture preserves the current entry. Keep separate tab history. Changes to system gesture and three-button insets must be verified on a device. Day’s latest list is ordered by descending event start, a point shows its time and an interval shows both endpoints. Only rows that open additional evidence have an action affordance.

## Responsive collection and geometry

| Width | Outer gutter | Two-card geometry at default scale | Mark / row / tile corners |
| --- | --- | --- | --- |
| 320 dp | 16 dp | One column, 288 dp | 8 / 17 / 22 dp |
| 380 dp | 20 dp | 166 + 8 + 166 dp | 8 / 17 / 22 dp |
| 411 dp | 20 dp | 181.5 + 8 + 181.5 dp | 8 / 17 / 22 dp |

The four-track grid uses an 8 dp gutter. Each tile spans two tracks when the viewport is at least 360 dp and font scale is below 1.3. At narrower widths or larger type use one full-width column, wrap at word boundaries and grow vertically. At default size allow two title lines before switching the row to a stacked layout if the full title needs more. Keep the full finding readable. One tile spans the available width. Three or more flow into subsequent rows in reading order. Use 16 dp control insets. Sample the corner arc as x = r × sign(cos t) × |cos t|^0.70 and y = r × sign(sin t) × |sin t|^0.70, within each corner quadrant. Clamp r to half the shortest side. Apply the same geometry to clips and backgrounds. Device raster comparison is pending.

Use neutral ink/paper for actions and selection checks; reserve periwinkle, mint, apricot and pale teal for Phone activity, Movement, Places and Health. Decorative cover hues are separate. An enabled neutral input or secondary button uses the visible #828282 edge. For paused Places use “Turn Places back on”; permission, sync-delay and zero-event variants are illustrated in the source availability specimen.
