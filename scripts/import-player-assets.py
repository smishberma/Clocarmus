#!/usr/bin/env python3
"""Convert the supplied SVGs to Android vectors. Requires Inkscape, a JDK, and resolved Gradle dependencies."""
import argparse
from copy import deepcopy
import shutil
from pathlib import Path
import subprocess
import xml.etree.ElementTree as ET

ET.register_namespace('', 'http://www.w3.org/2000/svg')
ET.register_namespace('xlink', 'http://www.w3.org/1999/xlink')

parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument('--group', choices=('main-player', 'menu-page', 'track-menu', 'shared', 'playlists-screen', 'track-collections', 'folders-screen', 'long-press', 'queue-screen', 'settings-screen', 'welcome-onboarding', 'library-scan-onboarding', 'app-drawer', 'about-sreen', 'animated-dividers', 'analog-clocks', 'folder-filter', 'podcast-mode'), help='Import only one asset directory')
parser.add_argument('--asset', help='Import only this SVG stem, for example no-album-art')
args = parser.parse_args()

ROOT = Path(__file__).resolve().parents[1]
if args.group in (None, 'animated-dividers'):
    raw = ROOT / 'app/src/main/res/raw'
    raw.mkdir(parents=True, exist_ok=True)
    for source, target in [('equalizer', 'divider_equalizer'), ('Color-Line', 'divider_color_line'), ('wave', 'divider_wave')]:
        if args.asset in (None, source):
            shutil.copyfile(ROOT / f'design/assets/animated-dividers/{source}.json', raw / f'{target}.json')
if args.group == 'animated-dividers':
    raise SystemExit(0)

WORK = ROOT / 'build/svg-import'
DEST = ROOT / 'app/src/main/res/drawable'
WORK.mkdir(parents=True, exist_ok=True)
DEST.mkdir(parents=True, exist_ok=True)
RETIRED_ASSETS = {
    'app-drawer/android-settings-button.svg',
    'app-drawer/android-settings-button-pressed.svg',
    'app-drawer/refresh-apps.svg',
    'app-drawer/search-apps.svg',
    'settings-screen/settings-icon.svg',
    'track-collections/playlist-button-toggle-on.svg',
    'track-menu/scroll-pill.svg',
}
FOREGROUND_BACKGROUND_IDS = {
    ('app-drawer-redesign', 'search_bar'): 'rect307',
    ('app-drawer-redesign', 'system_settings_button'): 'rect117-3',
    ('app-drawer-redesign', 'refresh_apps_button'): 'rect212',
    ('settings-screen', 'customize_button'): 'rect117-3',
    ('settings-screen', 'reset_all_button'): 'rect212',
}
cache = Path.home() / '.gradle/caches/modules-2/files-2.1'
jars = sorted(str(p) for p in cache.rglob('*.jar') if not p.name.endswith(('-sources.jar', '-javadoc.jar')))
if not jars:
    raise SystemExit('Run ./gradlew assembleDebug first to resolve the Android build tools.')
classpath = ':'.join(jars)
subprocess.run(['javac', '-cp', classpath, '-d', str(WORK), str(ROOT / 'scripts/ConvertPlayerSvg.java')], check=True)


def import_analog_clock(source):
    svg = '{http://www.w3.org/2000/svg}'
    label = '{http://www.inkscape.org/namespaces/inkscape}label'
    root = ET.parse(source).getroot()
    layer = root.find(f'{svg}g')
    detailed = source.stem == 'analog-clock-detailed'
    moving_parts = ('hour-hand', 'minute-hand', 'second-hand', 'center-dot')
    groups = [layer]
    if detailed:
        # The dial and hands can sit inside a transformed group within the layer.
        parents = {child: parent for parent in layer.iter() for child in parent}
        hour_hand = next(part for part in layer.iter() if part.get(label) == 'hour-hand')
        group = parents[hour_hand]
        while group is not layer:
            groups.insert(1, group)
            group = parents[group]
    clock = groups[-1]
    parts = {}
    for part in clock:
        name = part.get(label) or part.get('id')
        if detailed and name not in moving_parts:
            continue
        if name in parts:
            raise ValueError(f'{source.name}: duplicate clock part {name}')
        parts[name] = part
    view_box = root.attrib['viewBox']
    _, _, width, height = view_box.split()
    if detailed:
        face = tuple(part for part in clock if part.get(label) not in moving_parts)
    elif source.stem == 'analog-clock-clear':
        face = (parts['dial'],)
    else:
        face = (parts['dial'], parts['center-dot'])
    layers = {'face': face, 'hour_hand': (parts['hour-hand'],), 'minute_hand': (parts['minute-hand'],)}
    if detailed or source.stem == 'analog-clock-clear':
        layers['center_dot'] = (parts['center-dot'],)
    if 'second-hand' in parts:
        layers['second_hand'] = (parts['second-hand'],)
    for suffix, elements in layers.items():
        # Keep the shared viewport and the source transform around the dial and hands.
        drawable = ET.Element(f'{svg}svg', viewBox=view_box, width=width, height=height)
        definitions = root.find(f'{svg}defs')
        raster_face = detailed and suffix == 'face'
        if definitions is not None and len(definitions) and (not detailed or raster_face):
            drawable.append(deepcopy(definitions))
        group = drawable
        for source_group in groups:
            attributes = {key: value for key, value in source_group.attrib.items() if key != label}
            group = ET.SubElement(group, f'{svg}g', attributes)
        group.extend(deepcopy(elements))
        if source.stem == 'analog-clock-clear':
            # These clipped raster fragments only affect the color of a few tick edges.
            for element in group.iter():
                for image in element.findall(f'{svg}image'):
                    element.remove(image)
        for element in group.iter():
            element.attrib.pop(label, None)
        stem = f'{source.stem.replace("-", "_")}_{suffix}'
        prepared = WORK / f'{stem}.svg'
        ET.ElementTree(drawable).write(prepared, encoding='utf-8', xml_declaration=True)
        if raster_face:
            # Keep Inkscape's rendering of the dial's elliptical highlights and gradients.
            target = DEST.parent / 'drawable-nodpi' / f'{stem}.png'
            target.parent.mkdir(parents=True, exist_ok=True)
            subprocess.run(['inkscape', str(prepared), '--export-type=png',
                            '--export-width=1344', '--export-background-opacity=0',
                            f'--export-filename={target}'], check=True)
            print(target.relative_to(ROOT))
            continue
        if next(group.iter(f'{svg}text'), None) is not None:
            outlined = WORK / f'{stem}_outlined.svg'
            subprocess.run(['inkscape', str(prepared), '--export-text-to-path', '--export-plain-svg',
                            '--export-type=svg', f'--export-filename={outlined}'], check=True)
            prepared = outlined
        target = DEST / f'{stem}.xml'
        subprocess.run(['java', '-cp', f'{WORK}:{classpath}', 'ConvertPlayerSvg', str(prepared), str(target)], check=True)
        print(target.relative_to(ROOT))


def export_panel(source, filename, width):
    # Preserve transformed elliptical highlights in the PNG.
    target = DEST.parent / 'drawable-nodpi' / filename
    target.parent.mkdir(parents=True, exist_ok=True)
    subprocess.run(['inkscape', str(source), '--export-type=png', '--export-background-opacity=0',
                    f'--export-width={width}', f'--export-filename={target}'], check=True)
    print(target.relative_to(ROOT))


def export_shuffle_button(source):
    export_panel(source, 'track_shuffle_all_button.png', 1398)

    pressed = ET.parse(source)
    background = pressed.find(".//{http://www.w3.org/2000/svg}*[@id='rect73']")
    background.set('style', background.attrib['style'].replace('fill:#222233;', 'fill:#944e20;'))
    pressed_source = WORK / 'shuffle-all-button-pressed.svg'
    pressed.write(pressed_source, encoding='utf-8', xml_declaration=True)
    export_panel(pressed_source, 'track_shuffle_all_button_pressed.png', 1398)


def align_mute_icon(mute):
    svg = '{http://www.w3.org/2000/svg}'
    normal = ET.parse(ROOT / 'design/assets/shared/volume-slider-icon.svg').getroot()
    speaker_group = normal.find(f'{svg}g/{svg}g')
    speaker = speaker_group.find(f'{svg}path[@id="path198"]')
    for wave in ('path199', 'path200'):
        speaker_group.remove(speaker_group.find(f'{svg}path[@id="{wave}"]'))
    speaker.set('style', speaker.attrib['style'].replace('#000000', '#ffffff'))

    # Match the SVGs' visible speaker bounds (Inkscape --query-all, in source px).
    # Keep the normal path so both rendered speaker silhouettes match exactly.
    normal_x, normal_y, normal_height = 9.16459, 10.6496, 26.7004
    mute_x, mute_y, mute_height = 0.277247, 3.49289, 17.0142
    svg_units_per_px = 12.7 / 48
    scale = normal_height / mute_height * svg_units_per_px
    x = normal_x * svg_units_per_px - mute_x * scale
    y = normal_y * svg_units_per_px - mute_y * scale
    cross = mute.find(f'{svg}g[@id="g1"]')
    cross.set('transform', f'translate({x},{y}) scale({scale})')
    normal.append(cross)
    return normal


if args.group in (None, 'app-drawer') and args.asset in (None, 'dock-redesign01'):
    export_panel(ROOT / 'design/screens/app-drawer/re-design/dock-redesign01.svg', 'drawer_dock_panel.png', 880)

assets = ROOT / 'design/assets'
for source in sorted(assets.rglob('*.svg')):
    # Branding has separate adaptive layers and legacy PNG exports.
    if source.parent.name == 'logo-brand':
        continue
    if source.relative_to(assets).as_posix() in RETIRED_ASSETS:
        continue
    analog_clock = source.parent.parent.name == 'analog-clocks'
    collections_redesign = source.parent == assets / 'track-collections/redesign01'
    player_redesign = source.parent == assets / 'main-player/re-design'
    nested_group = analog_clock or collections_redesign or player_redesign or source.parent.name == 'app-drawer-redesign'
    asset_group = source.parent.parent.name if nested_group else source.parent.name
    if args.group and asset_group != args.group:
        continue
    if args.asset and source.stem != args.asset:
        continue
    if analog_clock:
        import_analog_clock(source)
        continue
    if collections_redesign and source.stem == 'panel':
        export_panel(source, 'collections_panel.png', 893)
        continue
    if asset_group == 'track-menu' and source.stem == 'shuffle-all-button':
        export_shuffle_button(source)
        continue
    if source.parent.name == 'settings-screen' and source.stem == 'Law-gradient':
        # Android vectors cannot preserve the transformed elliptical radial gradients.
        target = DEST.parent / 'drawable-nodpi/settings_law_gradient.png'
        target.parent.mkdir(parents=True, exist_ok=True)
        subprocess.run(['inkscape', str(source), '--export-type=png',
                        '--export-width=1644', f'--export-filename={target}'], check=True)
        print(target.relative_to(ROOT))
        continue
    name = (source.stem.removeprefix('podcast-mode-') if asset_group == 'podcast-mode' else source.stem).replace('-', '_')
    if collections_redesign and name.startswith('button_'):
        name = f'panel_{name}'
    prefix = {'menu-page': 'menu', 'track-menu': 'track', 'playlists-screen': '', 'track-collections': 'collections', 'folders-screen': 'folder', 'long-press': 'options', 'queue-screen': 'queue', 'settings-screen': 'settings', 'welcome-onboarding': 'welcome', 'library-scan-onboarding': 'scan', 'app-drawer': 'drawer', 'folder-filter': 'folder_filter', 'about-sreen': '', 'podcast-mode': 'podcast'}.get(asset_group, 'player')
    prepared = WORK / f'{prefix}_{source.name}'
    # Outlining text preserves Inter lettering in menu/repeat-one without a runtime SVG library.
    # Outline divider strokes too: Android vectors do not support SVG dash arrays.
    subprocess.run(['inkscape', str(source), '--export-text-to-path', '--export-plain-svg',
                    '--export-type=svg', f'--export-filename={prepared}',
                    *(['--actions=select-all;object-stroke-to-path;export-do'] if source.parent.name == 'folders-screen' or source.stem.startswith('divider-') else [])], check=True)
    # Inkscape can retain an unused mesh polyfill script after mesh effects are
    # removed. Scripts have no drawable content and are unsupported by Svg2Vector.
    tree = ET.parse(prepared)
    root = tree.getroot()
    omitted_id = FOREGROUND_BACKGROUND_IDS.get((source.parent.name, name))
    if source.stem == 'podcast-mode-inprogress-episode':
        # Compose draws the saved progress arc in place of the mockup's fixed arc.
        omitted_id = 'circle203'
    for parent in root.iter():
        for child in list(parent):
            if child.tag == '{http://www.w3.org/2000/svg}script' or (
                omitted_id is not None and child.get('id') == omitted_id
            ):
                parent.remove(child)
    if name == 'audio_mute':
        tree = ET.ElementTree(align_mute_icon(root))
    tree.write(prepared, encoding='utf-8', xml_declaration=True)
    if name == 'volume_slider':
        # Keep the supplied background path. Compose draws the changing fill and separate icon.
        tree = ET.parse(prepared)
        root = tree.getroot()
        for parent in root.iter():
            for child in list(parent):
                if child.get('id') in ('path190', 'g205'):
                    parent.remove(child)
        tree.write(prepared, encoding='utf-8', xml_declaration=True)
        name = 'volume_track'
    target = DEST / f'{prefix + "_" if prefix else ""}{name}.xml'
    subprocess.run(['java', '-cp', f'{WORK}:{classpath}', 'ConvertPlayerSvg', str(prepared), str(target)], check=True)
    print(target.relative_to(ROOT))

    xml = target.read_text()
    # Resolve SVG's default currentColor for vectors that Compose tints at runtime.
    for attribute in ('fillColor', 'strokeColor'):
        xml = xml.replace(f'android:{attribute}="currentColor"', f'android:{attribute}="#ff000000"')
    if name == 'no_album_art':
        # Intrinsic dp size is only a fallback; Compose supplies the square frame.
        xml = xml.replace('android:width="512dp"', 'android:width="200dp"').replace('android:height="512dp"', 'android:height="200dp"')
    if '<gradient' in xml or 'android:fillType=' in xml:
        # Compose parses these attributes on API 23 as well; platform-only lint cannot infer that.
        xml = xml.replace('<vector ', '<!-- Loaded with Compose painterResource; gradient/fillType verified on API 23. -->\n<vector xmlns:tools="http://schemas.android.com/tools" tools:ignore="UnusedAttribute" ', 1)
    target.write_text(xml)
    pressed_fills = {
        ('main-player', 'play_button01'): ('#ffffff', '#ff7f2a'),
        ('main-player', 'pause_button01'): ('#ffffff', '#ff7f2a'),
        ('app-drawer', 'menu_button_background'): ('#222233', '#944e20'),
        ('app-drawer', 'search_action_background'): ('#2a2a3c', '#944e20'),
        ('podcast-mode', 'close_button'): ('#2a2a3c', '#944e20'),
    }.get((asset_group, name))
    if pressed_fills is not None:
        resting_fill, pressed_fill = pressed_fills
        pressed = target.with_name(f'{target.stem}_pressed.xml')
        pressed.write_text(xml.replace(f'android:fillColor="{resting_fill}"', f'android:fillColor="{pressed_fill}"', 1))
        print(pressed.relative_to(ROOT))
    if name == 'no_album_art':
        (DEST.parent / 'drawable-nodpi/player_no_album_art.png').unlink(missing_ok=True)
