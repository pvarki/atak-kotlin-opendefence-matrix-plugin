// The plugin's user manual. Only its content is in this repo: formatting.typ, titlepage.svg and the fonts are the
// ATAK SDK's manual template, which tpp-manual adds when it builds the PDF for a TPP submission (README.md, Release,
// at the repo's root; docs/user_manual/README.md says how to write it).
// preview.typ stands in for formatting.typ to check the manual without the SDK; it is not the shipped layout.
// The SDK's template draws headings inline, so a heading that text follows needs a blank line after it.
#import "formatting.typ": *

// Screenshots (images/) sit beside the text they belong to, as in the ATAK plugin manuals: text on the left, cropped
// captures on the right in a column of the given width share, stacked, or side by side with `row: true`.
#let with-shots(body, width: 40%, row: false, ..paths) = {
  let shots = paths.pos().map(path => image(path, width: 100%))
  grid(
    columns: (1fr, width),
    column-gutter: 1.5em,
    body,
    if row { grid(columns: shots.len(), column-gutter: 0.8em, ..shots) } else { stack(spacing: 0.8em, ..shots) },
  )
}

// tpp-manual writes the plugin version and the ATAK line from the submitted zip into the two versions below.
#show: userguide.with(
  plugin-name: "OD Matrix",
  plugin-version: "0.0.0",
  platform: "ATAK",
  platform-version: "0.0.0",
)

#tak-slide[
  = Overview

  What the plugin does and for whom, in a few sentences, and what it needs before it works: a server, a data package,
  a key. One slide.
]

#tak-slide[
  = Use

  The plugin adds an icon to ATAK's toolbar. Tap it to open the plugin's pane. A plugin replaces this slide with its
  own tasks, one slide each, each with the screenshots that show it:

  // #with-shots([Text beside the capture.], width: 30%, "images/s01-pane.png")
]

#tak-slide[
  = Settings

  Each setting, what it changes, and its default.
]

#tak-slide[
  = Troubleshooting

  What the user sees when something is missing or wrong, and what to do about it.
]
