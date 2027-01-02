"""Static checks for Rinvo's two editorial palettes and token scales."""
from pathlib import Path
import re

root = Path(__file__).resolve().parents[1]
theme = root / 'android-native/app/src/main/java/im/irin/app/ui/theme'
def read(name):
    return (theme / (name + '.kt')).read_text()

def luminance(rgb):
    def linear(channel):
        c = channel / 255
        return c / 12.92 if c <= .04045 else ((c + .055) / 1.055)**2.4
    return sum(k * linear(v) for k,v in zip((.2126,.7152,.0722),bytes.fromhex(rgb)))

for mode in ('light', 'dark'):
    content = read('Color').split(mode+'ColorScheme(\n')[1].split('\n)')[0]
    palette = dict(re.findall(r'(\w+) = Color\(0xFF([A-F0-9]{6})\)', content))
    assert len(palette) == 48, len(palette)
    pairs = []
    for key in palette:
        if key.startswith('on'):
            other = key[2].lower() + key[3:].replace('FixedVariant','Fixed')
            pairs.append((key,other,4.5))
            if other.endswith('Fixed'):
                pairs.append((key,other+'Dim',4.5))
        if key.startswith('surface') and key != 'surfaceTint':
            for ink in ('onSurface','onSurfaceVariant','primary','error','outline','outlineVariant'):
                pairs.append((ink,key,3 if ink.startswith('outline') else 4.5))
    pairs.extend((k,'inverseSurface',4.5) for k in ('inverseOnSurface','inversePrimary'))
    for a,b,target in pairs:
        low,high = sorted(luminance(palette[x]) for x in (a,b))
        ratio = (high+.05)/(low+.05)
        assert ratio >= target,(mode,a,b,ratio)
    # Check overlay text against the darkest and lightest possible content.
    for token,base,inks in [('DOCK','surfaceContainerLow',['onSurfaceVariant']),
                            ('SHEET','surface',['onSurface','primary','error']),
                            ('PANEL','surfaceContainerHigh',['onSurface','onSurfaceVariant','primary']),
                            ('TINT','primaryContainer',['onSurface'])]:
        alpha=float(re.search(token+r'_OPACITY = ([0-9.]+)f',read('Color'))[1])
        for backdrop in ((0,0,0),(255,255,255)) if token in ('DOCK','SHEET') else (bytes.fromhex(palette['surface']),):
            rgb=''.join(f'{round(a*alpha+b*(1-alpha)):02X}' for a,b in zip(bytes.fromhex(palette[base]),backdrop))
            for ink in inks:
                lo,hi=sorted((luminance(rgb),luminance(palette[ink])))
                assert (hi+.05)/(lo+.05)>=4.5,(mode,token,ink,rgb)
    print(mode, len(palette), 'roles',len(pairs),'pairs passed')

assert all(int(x)%8==0 for x in re.findall(r'(\d+)\.dp',read('Spacing')))
faces = re.findall(r'= face\((\d+),',read('Type'))
assert len(faces)==15 and len(set(faces))<=7
radii = dict(re.findall(r'const val (\w+) = (\d+)',read('Shape')))
roles = re.findall(r'RoundedCornerShape\(ShapeTokens\.(\w+)\.dp\)',read('Shape'))
assert [radii[k] for k in roles] == ['4','8','12','16','24']
for path in theme.parent.parent.glob('*.kt'):
    assert 'RoundedCornerShape(' not in path.read_text(), path
assert 'setCornerRadius(dp(radius))' in (theme.parent.parent/'MainActivity.java').read_text()
assert 'dockShadow' not in read('Spacing')
assert all(token in read('Color') for token in ('FF9C5052','FFECC2BF','FFFFF5E4'))
assert 'FontFamily' in read('Type') and 'FastOutSlowInEasing' in read('Theme')
assert all(x in read('Theme') for x in ('short1 = 50','short3 = 150'))
for path in theme.glob('*.kt'):
    assert not re.search(r'linearGradient|\.blur\(|rememberInfiniteTransition|Lorem ipsum|tween\(',path.read_text())
assert 'DESIGN_RULES.md' in (root/'CLAUDE.md').read_text() and (root/'DESIGN_RULES.md').exists()
assert "dependsOn('detektDesign')" in (root/'android-native/app/build.gradle').read_text()
print('Token checks passed')
