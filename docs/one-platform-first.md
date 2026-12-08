# One platform first

Both platforms are built in the same feature by default. The product owner may let one platform land first, at any time before they merge the feature. Then:

- Open a follow-up feature issue for the held platform, blocked by this one, and move the held platform's open tickets under it.
- On the feature branch, mark each criterion the held platform doesn't meet yet, and the feature's index line if the whole feature is missing there, with `*(not yet on <platform>: #<follow-up feature>)*` (`docs/schema-template.md`). The product owner approves that schema commit as they did the first.
- The held platform's unmerged work stays on its ticket branches for the follow-up. The feature goes on with the other platform alone, and the follow-up removes the markers when it lands.

The schema stays true for both apps at all times.
