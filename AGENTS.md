# Throwing Wood for Android: agent guide

Kubb: Throwing Wood for Android, a port of the iPhone app
([throwingwood-apple](https://github.com/jthingelstad/throwingwood-apple)). The game itself is
[kubb-engine](https://github.com/jthingelstad/kubb-engine). **The web is the reference
client** (throwingwood.com, repository `throwingwood-web`): its words, numbers, layout
and protocol come first, and this app follows them, as the Apple apps do. `README.md` is
the overview for people; this file is the working rules; `docs/` is how things work.
`CLAUDE.md` is a symlink to this file. The workstream's state is `STATE.md` in the private
`throwingwood` repo.

Android Preview and Google Play share the app module. Steam has separate Windows x64,
Linux x64 and macOS arm64 images in desktop. See docs/PORTING.md, docs/PREVIEW.md
and docs/STEAM.md. The required `check` selects platforms with `python3 scripts/ci.py
origin/main`. Run focused tests while editing. Manual Actions runs always include
the complete matrix and package self-checks. A successful PR can cover the identical
tree on main. Unknown inputs require the full matrix.

## Rules

- **This repository is public.** Never commit a keystore, a signing password, a Play
  Console service account, an email, a local path or keys. The `.gitignore` covers the
  usual files; check anything new before adding it.
- **Pull requests only**; rebase merges. Codex reviews each one: fix or answer every
  finding. Jamie's standing approval: merge your own pull request once CI is green and
  Codex is handled.
- **The engine flows one way.** Vendor a tagged kubb-engine release, never a working
  tree, and never edit the vendored files: fix kubb-engine, then move to its next tag.
  Never write in the kubb-engine, web or iOS checkouts from here.
- **Determinism.** Every hash must match the web's (wasmoon 1.16, musl's math). Use Lua
  5.4.5 and musl's math compiled in, never the platform's libm (bionic). A failing golden
  test is a determinism bug, never a fixture to regenerate.
- **Never point a test or review tool at production**: no connection to throwingwood.com's
  pitch server or live api; everything local stays on 127.0.0.1.
- **Counts, not analytics of people**, the same fixed list as the Apple apps
  (throwingwood-apple docs/ANALYTICS.md). No analytics SDK.
- What the game is (levels, modes, how the throw works, when the app takes a new engine
  tag) is Jamie's call: bring options with a recommendation. So is anything in the Play
  Console: listings, testers, releases, price and account settings.
- **Worktrees go beside the checkout, never inside it.**
