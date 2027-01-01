# Rinvo Android

Editorial / NYT / Are.na, balanced density. Phone first, adaptive tablet panes.
Keep the existing launcher and brand artwork. Read android-native/app/src/main/java/im/irin/app/ui/theme before changing UI.

- Color.kt defines zinc paper and sparse red ink. Follow system light/dark. Wallpaper accent is on by default only when contrast passes. Error guidance always includes text.
- Type.kt defines PT Serif display/headlines with platform fallback for missing glyphs, system body, JetBrains Mono code. Use semantic roles and allow text scaling.
- Shape.kt uses square corners. Prefer ruled lists. If grouping requires a card, use a flat outlined surface without elevation or nested cards.
- Spacing.kt defines the 8 dp grid, 32 dp column gutter and 48 dp minimum controls. Use safe drawing and IME insets.
- Theme.kt defines linear 50 ms state and 150 ms image fades. Use native ripple for press feedback. No animated resizing. Respect reduced motion.
- Material Symbols Outlined only for new interface icons. Label interactive icons and expose selection and loading semantics.
- Ban generic gradients, filler text, arbitrary parameters, undeclared fonts, blurred surfaces, nested cards, generic feature grids and decorative motion.
- Preserve focus and selection across resize. Support predictive back, persistent field errors, pending actions, retry and empty states.

From android-native run gradle detektDesign lint with the same synthetic connection properties as the theme workflow. Review all eight rules manually as well.
