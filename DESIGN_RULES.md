# Rinvo Android

Compact utility suite with Material 3 Expressive interaction feedback. Phone first, adaptive tablet panes.
Keep the existing launcher and brand artwork. Read android-native/app/src/main/java/im/irin/app/ui/theme before changing UI.

- Color.kt uses logo brick red, blush and cream. Wallpaper accent is opt-in and checked for contrast. Keep error guidance legible in both modes.
- Type.kt uses system sans-serif and JetBrains Mono for code. Use semantic roles and allow text scaling.
- Shape.kt provides 4, 8, 12, 16 and 24 dp corners for controls and containers. Prefer quiet, flat surfaces.
- Spacing.kt defines the 8 dp grid, 16 dp gutter and 48 dp minimum controls. Use safe drawing and IME insets.
- Use short eased transitions, press feedback, selection and timer progress. Respect reduced motion.
- Use outlined Material icons. Label interactive icons and expose selection and loading semantics.
- Ban generic gradients, filler text, arbitrary parameters, undeclared fonts, blurred surfaces, nested cards, generic feature grids and decorative motion.
- Preserve focus and selection across resize. Support predictive back, persistent field errors, pending actions, retry and empty states.

From android-native run gradle detektDesign lint with the same synthetic connection properties as the theme workflow. Review all eight rules manually as well.
