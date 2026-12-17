iOS launch screen and app icon.

**Launch screen** (Info.plist `UILaunchScreen`, or a launch storyboard):
- Background colour `paper` #F7F6F2 (add it to the asset catalog as `LaunchBackground`, same in Dark).
- Image `LaunchLockup`: the lockup at 240 points wide (240 × 155.7), centred, never scaled. Use `LaunchLockup.pdf` as a single-scale image in the asset catalog, or the three PNGs. The app's first screen shows the same picture in the same place, so the hand-off is still.

**App icon** (Icon Composer, iOS 26 and later):
- One group, `Mark`, holding four layers, top first: `IconComposer-01-numeral.svg` (the paper 2), `IconComposer-02-front.svg` (the ink square), `IconComposer-03-back-rule.svg` (the ink outline of the back square), `IconComposer-04-back-fill.svg` (the heat-2 fill). Each is 1024 × 1024 with shapes only.
- Background: fill `paper` #F7F6F2 (`IconComposer-background.svg` if you prefer a layer).
- Appearances (Default, Dark, Clear, Tinted, Mono): the system derives them from these layers. Check each in Icon Composer's preview: the paper 2 must stay crisp on the ink square, and the back square's outline must still read in Tinted and Mono.
- Older Xcode or a flat set: `AppIcon-1024.png` (and `.svg`), the same artwork flattened on paper.
- Label under the icon: Up to 11 (CFBundleDisplayName).
