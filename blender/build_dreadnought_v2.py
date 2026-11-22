"""Rebuild starship 1 as a continuous, layered orbital battleship.

Run with:
    blender --background --python-exit-code 1 --python blender/build_dreadnought_v2.py

Model convention:
    +X = starboard, +Y = dorsal, +Z = bow.

This version deliberately avoids the repeated side-cube construction of the
previous prototype. The silhouette is driven by tapered faceted hull rings,
long armor belts, a continuous dorsal spine and three connected command
islands. Every lamp and mechanical detail intersects the hull or a structure
attached directly to it.
"""

import importlib.util
import math
import sys
from pathlib import Path

import bpy
from mathutils import Matrix, Vector


ROOT = Path(__file__).resolve().parents[1]
BLEND_PATH = ROOT / "blender" / "dreadnought.blend"
PREVIEW_PATH = ROOT / "build" / "dreadnought-v2-preview.png"


def load_builder_module():
    module_path = Path(__file__).with_name("build_dreadnought.py")
    spec = importlib.util.spec_from_file_location("dreadnought_builder_tools", module_path)
    module = importlib.util.module_from_spec(spec)
    sys.modules[spec.name] = module
    spec.loader.exec_module(module)
    return module


tools = load_builder_module()
Builder = tools.Builder
clear_scene = tools.clear_scene
create_material = tools.create_material
progress = tools.progress


# z, bottom half-width, bottom Y, waterline half-width, waterline Y,
# maximum half-width, maximum Y, shoulder half-width, shoulder Y,
# deck half-width, deck Y.
HULL_STATIONS = (
    (-11.55, 2.25, -2.05, 3.12, -1.58, 3.78, -0.28, 3.62, 0.92, 2.98, 1.30),
    (-10.35, 2.55, -2.30, 3.55, -1.70, 4.18, -0.25, 3.92, 0.96, 3.26, 1.31),
    (-8.30, 2.70, -2.38, 3.86, -1.74, 4.48, -0.20, 4.02, 0.98, 3.42, 1.29),
    (-5.40, 2.73, -2.30, 3.88, -1.66, 4.50, -0.12, 4.03, 1.01, 3.45, 1.27),
    (-2.10, 2.66, -2.18, 3.78, -1.56, 4.42, -0.03, 3.88, 1.04, 3.32, 1.23),
    (1.70, 2.52, -2.06, 3.57, -1.43, 4.18, 0.08, 3.58, 0.99, 3.04, 1.16),
    (4.70, 2.26, -1.88, 3.17, -1.25, 3.72, 0.17, 3.14, 0.92, 2.66, 1.04),
    (7.20, 1.91, -1.55, 2.66, -1.02, 3.06, 0.24, 2.57, 0.82, 2.16, 0.90),
    (9.35, 1.36, -1.12, 1.93, -0.74, 2.22, 0.33, 1.87, 0.68, 1.56, 0.70),
    (11.20, 0.77, -0.64, 1.10, -0.42, 1.28, 0.39, 1.05, 0.54, 0.88, 0.48),
    (12.75, 0.30, -0.25, 0.43, -0.15, 0.50, 0.42, 0.40, 0.46, 0.33, 0.38),
    (13.75, 0.055, -0.08, 0.08, -0.04, 0.10, 0.42, 0.080, 0.42, 0.055, 0.38),
)


def lerp(a, b, amount):
    return a + (b - a) * amount


def interpolate_station(z):
    if z <= HULL_STATIONS[0][0]:
        return HULL_STATIONS[0][1:]
    if z >= HULL_STATIONS[-1][0]:
        return HULL_STATIONS[-1][1:]
    for index in range(len(HULL_STATIONS) - 1):
        z0 = HULL_STATIONS[index][0]
        z1 = HULL_STATIONS[index + 1][0]
        if z0 <= z <= z1:
            amount = (z - z0) / (z1 - z0)
            first = HULL_STATIONS[index][1:]
            second = HULL_STATIONS[index + 1][1:]
            return tuple(lerp(a, b, amount) for a, b in zip(first, second))
    return HULL_STATIONS[-1][1:]


def make_materials():
    return {
        "HullBlack": create_material("HullBlack", "080a0d", 0.54, 0.54),
        "HullDark": create_material("HullDark", "171c22", 0.65, 0.43),
        "HullMid": create_material("HullMid", "38414a", 0.70, 0.38),
        "HullLight": create_material("HullLight", "6f7982", 0.68, 0.34),
        "HullSilver": create_material("HullSilver", "9aa3aa", 0.72, 0.30),
        "HullBlue": create_material("HullBlue", "263848", 0.60, 0.40),
        "DeepBlue": create_material("DeepBlue", "0e1d2c", 0.58, 0.40),
        "Trim": create_material("Trim", "090c10", 0.75, 0.32),
        "Gold": create_material("Gold", "aab3ba", 0.80, 0.26),
        "Ceramic": create_material("Ceramic", "bcc8d0", 0.28, 0.30),
        "CargoOrange": create_material("CargoOrange", "f4f8ff", 0.08, 0.24, 0.60),
        "WarmWindow": create_material("WarmWindow", "e4f3ff", 0.06, 0.22, 0.72),
        "HotWindow": create_material("HotWindow", "ffffff", 0.04, 0.20, 0.82),
        "TopLight": create_material("TopLight", "7e8994", 0.22, 0.32),
        "RingGlow": create_material("RingGlow", "edf8ff", 0.08, 0.22, 1.30),
        "RingBlue": create_material("RingBlue", "43b9ff", 0.08, 0.20, 1.65),
        "EngineCyan": create_material("EngineCyan", "62c9ff", 0.08, 0.20, 3.20),
        "EngineCore": create_material("EngineCore", "efffff", 0.03, 0.15, 4.10),
        "PlasmaBlue": create_material("PlasmaBlue", "79d8ff", 0.05, 0.18, 3.40),
    }


def hull_profile(station):
    (
        bottom_width, bottom_y,
        waterline_width, waterline_y,
        maximum_width, maximum_y,
        shoulder_width, shoulder_y,
        deck_width, deck_y,
    ) = station
    crown_y = deck_y + max(0.05, deck_width * 0.035)
    return (
        (-bottom_width * 0.58, bottom_y),
        (bottom_width * 0.58, bottom_y),
        (waterline_width, waterline_y),
        (maximum_width, maximum_y),
        (shoulder_width, shoulder_y),
        (deck_width * 0.91, deck_y),
        (deck_width * 0.53, crown_y),
        (0.0, crown_y + 0.045),
        (-deck_width * 0.53, crown_y),
        (-deck_width * 0.91, deck_y),
        (-shoulder_width, shoulder_y),
        (-maximum_width, maximum_y),
        (-waterline_width, waterline_y),
    )


def loft_rings(builder, name, stations, material, bevel=0.0):
    vertices = []
    faces = []
    ring_size = len(stations[0][1])
    for z, ring in stations:
        for x, y in ring:
            vertices.append((x, y, z))
    for index in range(len(stations) - 1):
        current = index * ring_size
        following = (index + 1) * ring_size
        for edge in range(ring_size):
            nxt = (edge + 1) % ring_size
            faces.append((
                current + edge,
                current + nxt,
                following + nxt,
                following + edge,
            ))
    faces.append(tuple(reversed(range(ring_size))))
    final = (len(stations) - 1) * ring_size
    faces.append(tuple(final + edge for edge in range(ring_size)))

    mesh = bpy.data.meshes.new(name + "Mesh")
    mesh.from_pydata(vertices, [], faces)
    mesh.validate()
    mesh.update()
    obj = bpy.data.objects.new(name, mesh)
    builder.collection.objects.link(obj)
    return builder.register(
        obj, name, material, bevel=bevel, bevel_segments=2, apply_rotation=False
    )


def chamfer_block(builder, name, location, width, depth, height, material,
                  chamfer=0.12, top_scale=0.90, bevel=0.0):
    x, y, z = location
    lower = height * 0.5
    upper_scale = top_scale
    footprint = (
        (-width * 0.5 + chamfer, -depth * 0.5),
        (width * 0.5 - chamfer, -depth * 0.5),
        (width * 0.5, -depth * 0.5 + chamfer),
        (width * 0.5, depth * 0.5 - chamfer),
        (width * 0.5 - chamfer, depth * 0.5),
        (-width * 0.5 + chamfer, depth * 0.5),
        (-width * 0.5, depth * 0.5 - chamfer),
        (-width * 0.5, -depth * 0.5 + chamfer),
    )
    vertices = []
    for sx, sz in footprint:
        vertices.append((x + sx, y - lower, z + sz))
    for sx, sz in footprint:
        vertices.append((
            x + sx * upper_scale,
            y + lower,
            z + sz * upper_scale,
        ))
    faces = [tuple(reversed(range(8)))]
    for index in range(8):
        nxt = (index + 1) % 8
        faces.append((index, nxt, 8 + nxt, 8 + index))
    faces.append(tuple(8 + index for index in range(8)))
    mesh = bpy.data.meshes.new(name + "Mesh")
    mesh.from_pydata(vertices, [], faces)
    mesh.validate()
    mesh.update()
    obj = bpy.data.objects.new(name, mesh)
    builder.collection.objects.link(obj)
    return builder.register(
        obj, name, material, bevel=bevel, bevel_segments=2, apply_rotation=False
    )


def side_panel(builder, name, side, z0, z1, y0, y1, material,
               width_level=2, outward=0.025, thickness=0.12, bevel=0.015):
    """Create one tapered armor plate whose inner half intersects the hull."""
    first = interpolate_station(z0)
    second = interpolate_station(z1)
    x0 = side * (first[width_level] + outward)
    x1 = side * (second[width_level] + outward)
    inner0 = x0 - side * thickness
    inner1 = x1 - side * thickness
    # Two z stations, four Y/X points each, joined as a closed prism.
    vertices = [
        (x0, y0, z0), (x0, y1, z0), (inner0, y1, z0), (inner0, y0, z0),
        (x1, y0, z1), (x1, y1, z1), (inner1, y1, z1), (inner1, y0, z1),
    ]
    faces = (
        (0, 1, 2, 3),
        (4, 7, 6, 5),
        (0, 4, 5, 1),
        (3, 2, 6, 7),
        (0, 3, 7, 4),
        (1, 5, 6, 2),
    )
    mesh = bpy.data.meshes.new(name + "Mesh")
    mesh.from_pydata(vertices, [], faces)
    mesh.validate()
    mesh.update()
    obj = bpy.data.objects.new(name, mesh)
    builder.collection.objects.link(obj)
    return builder.register(
        obj, name, material, bevel=bevel, bevel_segments=1, apply_rotation=False
    )


def longitudinal_box(builder, name, x, y, z0, z1, width0, width1,
                     height, material, bevel=0.015):
    """A long low box with tapered ends along Z, used only for mechanical rails."""
    section0 = (
        (-width0 * 0.5, y - height * 0.5),
        (width0 * 0.42, y - height * 0.5),
        (width0 * 0.5, y),
        (width0 * 0.42, y + height * 0.5),
        (-width0 * 0.42, y + height * 0.5),
        (-width0 * 0.5, y),
    )
    section1 = tuple((px + (width1 - width0) * 0.35, py) for px, py in section0)
    return loft_rings(
        builder,
        name,
        ((z0, tuple((px + x, py) for px, py in section0)),
         (z1, tuple((px + x, py) for px, py in section1))),
        material,
        bevel=bevel,
    )


def tapered_spine(builder, name, z0, z1, width0, width1, bottom0, bottom1,
                  top0, top1, material, bevel=0.02):
    station0 = (
        (-width0, bottom0), (width0, bottom0),
        (width0 * 0.90, top0), (width0 * 0.55, top0 + 0.08),
        (-width0 * 0.55, top0 + 0.08), (-width0 * 0.90, top0),
    )
    station1 = (
        (-width1, bottom1), (width1, bottom1),
        (width1 * 0.90, top1), (width1 * 0.55, top1 + 0.08),
        (-width1 * 0.55, top1 + 0.08), (-width1 * 0.90, top1),
    )
    return loft_rings(
        builder, name, ((z0, station0), (z1, station1)), material, bevel=bevel
    )


def build_main_hull(builder):
    progress("Building continuous faceted hull")
    hull_rings = tuple((station[0], hull_profile(station[1:])) for station in HULL_STATIONS)
    loft_rings(builder, "Hull_ContinuousArmoredKeel", hull_rings, "HullDark", 0.025)

    # A slightly darker lower blade makes the keel read as a separate armored
    # layer without introducing a detached underside.
    lower = []
    for z, *values in HULL_STATIONS:
        bottom_width, bottom_y = values[0], values[1]
        waterline_width, waterline_y = values[2], values[3]
        s = 0.58
        ring = (
            (-bottom_width * s, bottom_y - 0.08),
            (bottom_width * s, bottom_y - 0.08),
            (bottom_width * 0.93, bottom_y + 0.24),
            (waterline_width * 0.96, waterline_y),
            (-waterline_width * 0.96, waterline_y),
            (-bottom_width * 0.93, bottom_y + 0.24),
        )
        lower.append((z, ring))
    loft_rings(builder, "Hull_VentralBlade", tuple(lower), "HullBlack", 0.018)

    # Large armor shells replace the previous row of vertical boxes.
    for side in (-1.0, 1.0):
        tag = "L" if side < 0.0 else "R"
        for index, (z0, z1, y0, y1, level, material) in enumerate((
            (-10.25, -4.30, -1.42, 0.10, 2, "HullMid"),
            (-4.12, 1.52, -1.46, 0.16, 2, "HullMid"),
            (1.72, 4.85, -1.25, 0.12, 2, "HullDark"),
            (-9.85, -2.55, 0.18, 0.82, 6, "HullBlue"),
            (-2.32, 3.68, 0.16, 0.87, 6, "HullLight"),
            (3.88, 7.08, 0.13, 0.77, 6, "HullDark"),
        )):
            side_panel(
                builder,
                "ArmorShell-%s-%02d" % (tag, index),
                side, z0, z1, y0, y1, material,
                width_level=level, outward=0.035 + index * 0.002,
                thickness=0.24, bevel=0.025,
            )

        # Long, tapered structural belts follow the actual hull planform.
        for index, (y, height, material) in enumerate((
            (-1.72, 0.106, "Gold"),
            (-1.18, 0.082, "HullSilver"),
            (-0.72, 0.076, "Trim"),
            (0.33, 0.086, "HullLight"),
            (0.66, 0.064, "Trim"),
        )):
            side_panel(
                builder, "FlankBelt-%s-%02d" % (tag, index), side,
                -10.20, 6.92, y - height, y + height,
                material, width_level=2 if y < 0.15 else 6,
                outward=0.065, thickness=0.20, bevel=0.008,
            )

        # Broad stern-to-mid launch deck and two recessed service bays.
        side_panel(
            builder, "LaunchDeck-%s" % tag, side,
            -7.70, 2.95, -1.05, 0.34, "DeepBlue",
            width_level=2, outward=0.085, thickness=0.12, bevel=0.012,
        )
        for index, (z0, z1) in enumerate(((-6.55, -3.78), (0.12, 3.28))):
            side_panel(
                builder, "HangarInset-%s-%02d" % (tag, index), side,
                z0, z1, -0.93, 0.17, "HullBlack",
                width_level=2, outward=0.128, thickness=0.055, bevel=0.006,
            )
            for edge in (z0 + 0.06, z1 - 0.06):
                side_panel(
                    builder, "HangarFrameZ-%s-%02d-%s" % (tag, index, str(edge)),
                    side, edge - 0.045, edge + 0.045, -1.06, 0.30,
                    "HullSilver", width_level=2, outward=0.170,
                    thickness=0.075, bevel=0.006,
                )
            for y in (-1.00, 0.26):
                side_panel(
                    builder, "HangarFrameY-%s-%02d-%s" % (tag, index, str(y)),
                    side, z0, z1, y - 0.045, y + 0.045,
                    "HullMid", width_level=2, outward=0.168,
                    thickness=0.070, bevel=0.006,
                )
            for light_index in range(4):
                z = lerp(z0 + 0.35, z1 - 0.35, light_index / 3.0)
                x = side * (interpolate_station(z)[2] + 0.195)
                builder.box(
                    "HangarLight-%s-%02d-%02d" % (tag, index, light_index),
                    (x, 0.12, z), (0.035, 0.10, 0.23),
                    "RingBlue" if (index + light_index) % 3 == 0 else "WarmWindow",
                    bevel=0.004,
                )

        # Six deep structural frames read as ribs, not as a repeated cube wall.
        for index, z in enumerate((-9.10, -7.25, -4.70, -1.80, 1.38, 4.55)):
            side_panel(
                builder, "StructuralRib-%s-%02d" % (tag, index), side,
                z - 0.075, z + 0.075, -1.54, 0.74,
                "HullDark", width_level=2, outward=0.105,
                thickness=0.26, bevel=0.010,
            )
            builder.cylinder_between(
                "RibTopBrace-%s-%02d" % (tag, index),
                (side * (interpolate_station(z - 0.10)[6] + 0.10), 0.70, z - 0.10),
                (side * (interpolate_station(z + 0.10)[6] + 0.10), 1.02, z + 0.10),
                0.036, "Gold", segments=8,
            )

        # Three connected armored side pods break up the long flank and carry
        # the close-in sensor and weapon fit. Their thick inner shells pass
        # through the hull armor.
        for index, (z0, z1, pod_material) in enumerate((
            (-6.45, -4.85, "HullMid"),
            (-1.05, 0.78, "HullDark"),
            (3.25, 4.98, "HullMid"),
        )):
            side_panel(
                builder, "FlankPod-%s-%02d" % (tag, index), side,
                z0, z1, -0.52, 0.30, pod_material,
                width_level=2, outward=0.33, thickness=0.56, bevel=0.030,
            )
            center_z = (z0 + z1) * 0.5
            outer_x = side * (interpolate_station(center_z)[2] + 0.38)
            builder.box(
                "FlankPodSensor-%s-%02d" % (tag, index),
                (outer_x, 0.19, center_z),
                (0.045, 0.10, 0.36),
                "RingBlue" if index == 1 else "WarmWindow",
                bevel=0.004,
            )
            builder.box(
                "FlankPodVent-%s-%02d" % (tag, index),
                (outer_x, -0.30, center_z),
                (0.055, 0.22, 0.54),
                "HullBlack", bevel=0.008,
            )

        # Segmented external power conduits follow the sheer instead of
        # floating as one straight pipe outside the tapered planform.
        conduit_points = tuple((z, interpolate_station(z)[4] + 0.14)
                               for z in (-9.45, -7.15, -4.45, -1.40, 1.90, 5.25, 7.15))
        for index in range(len(conduit_points) - 1):
            z0, width0 = conduit_points[index]
            z1, width1 = conduit_points[index + 1]
            builder.cylinder_between(
                "FlankConduit-%s-%02d" % (tag, index),
                (side * width0, 0.76, z0),
                (side * width1, 0.76, z1),
                0.040, "Gold" if index % 2 else "HullSilver",
                segments=8,
            )

        # Flush portholes and larger rectangular task lights.
        for index, z in enumerate((-8.55, -6.25, -3.55, -1.22, 1.15, 3.42, 5.62, 7.30)):
            x = side * (interpolate_station(z)[4] + 0.148)
            builder.box(
                "FlankWindow-%s-%02d" % (tag, index),
                (x, 0.48, z), (0.055, 0.105, 0.34),
                "WarmWindow" if index % 4 < 2 else "RingBlue",
                bevel=0.004,
            )


def build_dorsal_deck(builder):
    progress("Building continuous dorsal decks and armor terraces")
    main_deck = (
        (-10.35, ((-2.25, 1.18), (2.25, 1.18), (2.48, 1.42), (-2.48, 1.42),
                  (-2.25, 1.18))),
        (-8.20, ((-2.58, 1.19), (2.58, 1.19), (2.78, 1.50), (-2.78, 1.50),
                 (-2.58, 1.19))),
        (-3.00, ((-2.65, 1.18), (2.65, 1.18), (2.78, 1.52), (-2.78, 1.52),
                 (-2.65, 1.18))),
        (2.20, ((-2.42, 1.14), (2.42, 1.14), (2.55, 1.46), (-2.55, 1.46),
                (-2.42, 1.14))),
        (5.90, ((-1.92, 1.05), (1.92, 1.05), (2.04, 1.34), (-2.04, 1.34),
                (-1.92, 1.05))),
        (8.90, ((-1.06, 0.82), (1.06, 0.82), (1.16, 1.03), (-1.16, 1.03),
                (-1.06, 0.82))),
        (11.55, ((-0.38, 0.52), (0.38, 0.52), (0.44, 0.66), (-0.44, 0.66),
                 (-0.38, 0.52))),
    )
    loft_rings(builder, "DorsalDeck_ContinuousBase", main_deck, "HullDark", 0.02)

    # The central ridge is a single uninterrupted shape from stern to bow.
    ridge = (
        (-9.85, ((-1.70, 1.42), (1.70, 1.42), (1.26, 1.75), (-1.26, 1.75),
                 (-1.70, 1.42))),
        (-7.25, ((-1.95, 1.42), (1.95, 1.42), (1.46, 1.90), (-1.46, 1.90),
                 (-1.95, 1.42))),
        (-1.20, ((-2.02, 1.41), (2.02, 1.41), (1.55, 1.96), (-1.55, 1.96),
                 (-2.02, 1.41))),
        (4.10, ((-1.72, 1.37), (1.72, 1.37), (1.28, 1.84), (-1.28, 1.84),
                (-1.72, 1.37))),
        (7.80, ((-1.02, 1.15), (1.02, 1.15), (0.72, 1.48), (-0.72, 1.48),
                (-1.02, 1.15))),
        (10.80, ((-0.24, 0.70), (0.24, 0.70), (0.17, 0.82), (-0.17, 0.82),
                 (-0.24, 0.70))),
    )
    loft_rings(builder, "DorsalDeck_RaisedSpine", ridge, "HullMid", 0.025)

    # Broad, shallow terraces create a readable top hierarchy.
    for index, (z0, z1, half_width, material) in enumerate((
        (-9.45, -5.75, 1.82, "HullDark"),
        (-5.45, -1.35, 2.08, "HullMid"),
        (-1.05, 3.35, 1.92, "HullDark"),
        (3.65, 7.15, 1.58, "HullMid"),
    )):
        tapered_spine(
            builder, "DorsalTerrace-%02d" % index, z0, z1,
            half_width, half_width * 0.90,
            1.94, 1.84, 2.03 if index % 2 == 0 else 2.07, 1.96,
            material, bevel=0.018,
        )
        builder.box(
            "DorsalTerraceInset-%02d" % index,
            (0.0, 2.045 if index % 2 == 0 else 2.085, (z0 + z1) * 0.5),
            (half_width * 0.82, 0.045, z1 - z0 - 0.32),
            "HullBlack", bevel=0.010,
        )

    # Deck-edge rails and broken rectangular trim follow the taper.
    for side in (-1.0, 1.0):
        tag = "L" if side < 0.0 else "R"
        for index, (z0, z1) in enumerate((
            (-9.85, -5.45), (-5.22, -1.20), (-0.96, 3.42), (3.70, 7.15),
        )):
            side_panel(
                builder, "DeckShoulderRail-%s-%02d" % (tag, index), side,
                z0, z1, 1.10, 1.27, "HullSilver",
                width_level=6, outward=0.045, thickness=0.16, bevel=0.008,
            )
            side_panel(
                builder, "DeckShoulderShadow-%s-%02d" % (tag, index), side,
                z0 + 0.08, z1 - 0.08, 1.29, 1.36, "Trim",
                width_level=6, outward=0.020, thickness=0.12, bevel=0.005,
            )

    # Longitudinal recessed service trench and two elevated walkways.
    longitudinal_box(
        builder, "DorsalServiceTrench", 0.0, 2.105, -8.90, 7.15,
        0.36, 0.16, 0.055, "HullBlack", bevel=0.006,
    )
    for side in (-1.0, 1.0):
        longitudinal_box(
            builder, "DorsalWalkway-%s" % ("L" if side < 0.0 else "R"),
            side * 0.64, 2.105, -8.75, 7.04, 0.24, 0.11,
            0.070, "Gold", bevel=0.005,
        )

    # A continuous command causeway ties the three islands together and
    # creates the very long ridge visible in the reference.
    tapered_spine(
        builder, "DorsalCommandCauseway", -8.55, 7.10,
        0.54, 0.24, 2.08, 1.56, 2.20, 1.66,
        "HullDark", bevel=0.012,
    )
    for side in (-1.0, 1.0):
        longitudinal_box(
            builder, "CausewayRail-%s" % ("L" if side < 0.0 else "R"),
            side * 0.42, 2.22, -8.30, 6.86,
            0.075, 0.045, 0.095, "HullSilver", bevel=0.004,
        )

    # Broad raked deck modules sit on both sides of the spine. They add
    # equipment mass without rebuilding the old repetitive side-cube wall.
    for side in (-1.0, 1.0):
        tag = "L" if side < 0.0 else "R"
        for index, (z, width, depth, height, material) in enumerate((
            (-8.45, 0.82, 1.32, 0.18, "HullMid"),
            (-6.92, 0.64, 0.92, 0.15, "HullDark"),
            (-3.85, 0.78, 1.44, 0.19, "HullMid"),
            (-2.45, 0.62, 0.84, 0.14, "HullDark"),
            (1.20, 0.70, 1.05, 0.16, "HullMid"),
            (2.85, 0.76, 1.38, 0.18, "HullDark"),
            (6.15, 0.56, 0.86, 0.13, "HullMid"),
        )):
            x = side * (1.74 if abs(z) < 6.8 else 1.35)
            chamfer_block(
                builder, "DorsalModule-%s-%02d" % (tag, index),
                (x, 1.54 + height * 0.5, z),
                width, depth, height, material,
                chamfer=min(0.10, width * 0.18),
                top_scale=0.86, bevel=0.014,
            )
            builder.box(
                "DorsalModuleCap-%s-%02d" % (tag, index),
                (x, 1.55 + height, z),
                (width * 0.58, 0.045, depth * 0.54),
                "HullBlack", bevel=0.005,
            )


def add_window_pair(builder, name, side, x, y, z, count=3, spacing=0.25,
                    material="WarmWindow"):
    for index in range(count):
        builder.box(
            "%s-%02d" % (name, index),
            (x, y, z + (index - (count - 1) * 0.5) * spacing),
            (0.045, 0.10, 0.16), material, bevel=0.004,
        )


def command_island(builder, name, z, base_width, base_depth, base_y,
                   levels, chamfer=0.16):
    y = base_y
    previous_height = 0.24
    for index, (width, depth, height, material) in enumerate(levels):
        center_y = y + height * 0.5
        chamfer_block(
            builder, "%s-Tier%d" % (name, index + 1),
            (0.0, center_y, z), width, depth, height, material,
            chamfer=min(chamfer, width * 0.18, depth * 0.18),
            top_scale=0.92 - index * 0.015, bevel=0.025,
        )
        y += height
        previous_height = height

    # Front and side bridge glazing is inset into the top tier.
    top_width, top_depth, _, _ = levels[-1]
    top_y = base_y + sum(level[2] for level in levels)
    front_z = z + top_depth * 0.49
    builder.box(
        "%s-FrontGlazing" % name,
        (0.0, top_y - previous_height * 0.44, front_z),
        (min(0.92, top_width * 0.66), 0.085, 0.045),
        "HotWindow", bevel=0.004,
    )
    for side in (-1.0, 1.0):
        add_window_pair(
            builder, "%s-SideGlazing-%s" % (name, "L" if side < 0.0 else "R"),
            side, side * (top_width * 0.47), top_y - previous_height * 0.42,
            z, count=3, spacing=0.18,
        )
    return y


def build_superstructures(builder):
    progress("Building connected command islands")

    # Aft command island: the main silhouette anchor.
    aft_top = command_island(
        builder, "AftCommandIsland", -6.15, 2.70, 2.52, 2.10,
        (
            (3.08, 2.72, 0.34, "HullMid"),
            (2.52, 2.24, 0.38, "HullDark"),
            (1.92, 1.72, 0.44, "HullLight"),
            (1.24, 1.08, 0.32, "HullMid"),
        ),
    )
    # Connected sensor bridge and stepped outriggers.
    builder.box(
        "AftCommandIsland-BridgeDeck", (0.0, aft_top + 0.12, -6.15),
        (1.62, 0.18, 1.42), "HullDark", bevel=0.035,
    )
    builder.cylinder(
        "AftCommandIsland-Mast", (0.0, aft_top + 0.56, -6.15),
        0.075, 0.75, "HullSilver", segments=16, bevel=0.012,
    )
    for side in (-1.0, 1.0):
        chamfer_block(
            builder, "AftCommandIsland-Outrigger-%s"
            % ("L" if side < 0.0 else "R"),
            (side * 1.48, 2.62, -6.15), 1.02, 1.90, 0.30,
            "HullDark", chamfer=0.10, top_scale=0.90, bevel=0.018,
        )

    # Midship command block with a long elevated bridge.
    mid_top = command_island(
        builder, "MidCommandIsland", 0.10, 2.44, 2.34, 2.12,
        (
            (2.70, 2.52, 0.30, "HullDark"),
            (2.10, 1.96, 0.32, "HullMid"),
            (1.52, 1.34, 0.36, "HullLight"),
        ),
    )
    builder.box(
        "MidCommandIsland-LongBridge", (0.0, mid_top + 0.16, 0.10),
        (1.30, 0.25, 1.82), "HullDark", bevel=0.04,
    )
    for side in (-1.0, 1.0):
        add_window_pair(
            builder, "MidCommandIsland-LongWindow-%s"
            % ("L" if side < 0.0 else "R"),
            side, side * 0.67, mid_top + 0.17, 0.10,
            count=4, spacing=0.28,
        )

    # Forward fire-control island, integrated into the tapering ridge.
    forward_top = command_island(
        builder, "ForwardControlIsland", 5.40, 1.66, 1.58, 1.44,
        (
            (1.86, 1.75, 0.27, "HullMid"),
            (1.30, 1.25, 0.30, "HullDark"),
            (0.82, 0.78, 0.24, "HullSilver"),
        ),
        chamfer=0.12,
    )
    builder.cylinder(
        "ForwardControlIsland-Sensor", (0.0, forward_top + 0.38, 5.40),
        0.11, 0.64, "HullDark", segments=16, bevel=0.010,
    )
    builder.cylinder(
        "ForwardControlIsland-SensorCap", (0.0, forward_top + 0.72, 5.40),
        0.15, 0.08, "RingGlow", segments=16, bevel=0.006,
    )

    # Aft mast beacon is small so Bloom does not wash out the tiered command
    # block. The lamp housing intersects the mast.
    builder.cylinder(
        "AftCommandIsland-MastCap", (0.0, aft_top + 0.95, -6.15),
        0.13, 0.10, "TopLight", segments=16, bevel=0.008,
    )
    builder.box(
        "AftCommandIsland-Beacon", (0.0, aft_top + 1.03, -6.15),
        (0.075, 0.045, 0.16), "RingGlow", bevel=0.006,
    )


def build_top_armament(builder):
    progress("Building integrated dorsal batteries")
    # Main gun positions: low, faceted turrets with short twin barrels.
    for index, (x, z, scale) in enumerate((
        (0.0, -9.10, 1.04),
        (0.0, -3.55, 1.16),
        (0.0, 2.55, 1.08),
        (-1.20, 7.18, 0.78),
        (1.20, 7.18, 0.78),
    )):
        base_y = 2.00 if abs(x) < 0.1 else 1.50
        chamfer_block(
            builder, "MainTurret-%02d" % index, (x, base_y + 0.10, z),
            1.26 * scale, 1.30 * scale, 0.20, "HullDark",
            chamfer=0.20, top_scale=0.78, bevel=0.025,
        )
        chamfer_block(
            builder, "MainTurretCap-%02d" % index, (x, base_y + 0.28, z),
            0.88 * scale, 0.94 * scale, 0.18, "HullLight",
            chamfer=0.18, top_scale=0.72, bevel=0.020,
        )
        for barrel in (-0.22, 0.22):
            builder.box(
                "MainTurretBarrel-%02d-%d" % (index, 0 if barrel < 0 else 1),
                (x + barrel * scale, base_y + 0.28, z + 0.82 * scale),
                (0.075, 0.075, 1.16 * scale), "HullSilver", bevel=0.006,
            )
            builder.box(
                "MainTurretBarrelSleeve-%02d-%d" % (index, 0 if barrel < 0 else 1),
                (x + barrel * scale, base_y + 0.28, z + 0.42 * scale),
                (0.14, 0.14, 0.34 * scale), "HullMid", bevel=0.010,
            )

    # Small close-in weapon pods sit on real deck shoulders.
    for index, (side, z) in enumerate((
        (-1.0, -7.85), (1.0, -7.85), (-1.0, -1.72), (1.0, -1.72),
        (-1.0, 4.12), (1.0, 4.12),
    )):
        x = side * 1.60
        chamfer_block(
            builder, "CloseInWeapon-%02d" % index, (x, 1.53, z),
            0.62, 0.72, 0.16, "HullDark",
            chamfer=0.10, top_scale=0.72, bevel=0.014,
        )
        builder.cylinder(
            "CloseInWeaponBarrel-%02d" % index,
            (x, 1.67, z + 0.46), 0.060, 0.60, "HullSilver",
            segments=12, rotation=(math.pi * 0.5, 0.0, 0.0), bevel=0.004,
        )

    # Deck vents are recessed strips with connected end caps.
    for side in (-1.0, 1.0):
        for index, z in enumerate((-8.85, -4.75, -0.70, 3.95)):
            x = side * 2.10
            builder.box(
                "DorsalVent-%s-%02d" % ("L" if side < 0.0 else "R", index),
                (x, 1.40, z), (0.38, 0.055, 0.88), "HullBlack", bevel=0.008,
            )
            for cap in (-0.48, 0.48):
                builder.box(
                    "DorsalVentCap-%s-%02d-%s"
                    % ("L" if side < 0.0 else "R", index, str(cap)),
                    (x, 1.43, z + cap), (0.46, 0.10, 0.09),
                    "HullSilver", bevel=0.006,
                )


def build_bow(builder):
    progress("Building layered dagger bow")
    # Converging shoulder armor and weapon rails extend from the main hull to
    # the narrow prow, giving the bow a continuous multi-layer silhouette.
    for side in (-1.0, 1.0):
        tag = "L" if side < 0.0 else "R"
        for index, (z0, z1, y0, y1, material) in enumerate((
            (5.35, 8.40, 0.15, 0.80, "HullMid"),
            (6.15, 9.45, 0.58, 1.05, "HullDark"),
            (7.10, 10.80, 0.26, 0.68, "HullLight"),
            (8.00, 12.10, -0.60, 0.10, "HullDark"),
        )):
            side_panel(
                builder, "BowArmor-%s-%02d" % (tag, index), side,
                z0, z1, y0, y1, material,
                width_level=6 if y0 > 0.0 else 2,
                outward=0.055, thickness=0.17, bevel=0.018,
            )

        # Two long embedded running lights underline the dagger point.
        for index, z in enumerate((8.00, 9.06, 10.10, 11.05)):
            x = side * (interpolate_station(z)[4] + 0.115)
            builder.box(
                "BowRunningLight-%s-%02d" % (tag, index),
                (x, 0.19, z), (0.042, 0.07, 0.30),
                "RingGlow" if index % 2 == 0 else "RingBlue",
                bevel=0.004,
            )

    # Central forward rail is recessed into the upper prow.
    builder.box(
        "BowRailTrench", (0.0, 0.53, 8.55),
        (0.27, 0.075, 4.72), "HullBlack", bevel=0.006,
    )
    for side in (-1.0, 1.0):
        builder.box(
            "BowRail-%s" % ("L" if side < 0.0 else "R"),
            (side * 0.26, 0.61, 8.55),
            (0.13, 0.10, 4.90), "HullSilver", bevel=0.008,
        )

    # Ventral emitter is physically merged into the keel blade.
    builder.box(
        "VentralEmitterHousing", (0.0, -2.62, 1.25),
        (2.72, 0.46, 3.66), "HullDark", bevel=0.065,
    )
    builder.box(
        "VentralEmitterArmor", (0.0, -2.88, 1.25),
        (2.15, 0.18, 3.16), "HullMid", bevel=0.035,
    )
    for index in range(5):
        builder.box(
            "VentralEmitterLens-%02d" % index,
            (0.0, -2.985, -0.10 + index * 0.67),
            (1.22, 0.065, 0.31),
            "RingBlue" if index % 2 == 0 else "RingGlow",
            bevel=0.010,
        )


def build_stern(builder):
    progress("Building integrated stern engine bank")
    builder.box(
        "SternEngineSpine", (0.0, -1.70, -10.45),
        (6.55, 2.64, 1.78), "HullDark", bevel=0.095,
    )
    builder.box(
        "SternEngineUpperArmor", (0.0, -0.10, -10.20),
        (5.90, 0.62, 1.72), "HullMid", bevel=0.055,
    )
    builder.box(
        "SternEngineLowerArmor", (0.0, -3.22, -10.18),
        (5.50, 0.36, 1.82), "HullLight", bevel=0.045,
    )

    # Coordinates match the four runtime flame origins.
    for tag, x in (("L", -2.898), ("R", 2.898)):
        for row, y in enumerate((-2.70, -1.80)):
            builder.box(
                "EngineHousing-%s-%d" % (tag, row),
                (x, y, -10.96), (1.56, 0.88, 1.22),
                "HullMid", bevel=0.070,
            )
            builder.cylinder(
                "EngineBell-%s-%d" % (tag, row),
                (x, y, -11.17), 0.72, 0.94, "HullDark",
                segments=36, bevel=0.025, radius_top=0.52,
            )
            builder.cylinder(
                "EngineInner-%s-%d" % (tag, row),
                (x, y, -11.46), 0.54, 0.14, "HullBlack",
                segments=36, bevel=0.010,
            )
            builder.torus_z(
                "EngineGlowRing-%s-%d" % (tag, row),
                (x, y, -11.535), 0.44, 0.046,
                "EngineCyan", major_segments=44, minor_segments=7,
            )
            builder.cylinder(
                "EngineCore-%s-%d" % (tag, row),
                (x, y, -11.505), 0.30, 0.09, "EngineCore",
                segments=36, bevel=0.0,
            )

    # Radiator banks remain within the stern armor silhouette.
    for index in range(13):
        x = -2.34 + index * 0.39
        builder.box(
            "SternRadiator-%02d" % index, (x, 0.62, -10.94),
            (0.15, 0.48, 0.78),
            "HullBlue" if index % 3 else "HullSilver", bevel=0.010,
        )


def build_navigation_lights(builder):
    progress("Embedding white and blue rectangular navigation lights")
    for side in (-1.0, 1.0):
        tag = "L" if side < 0.0 else "R"
        x = side * (interpolate_station(2.4)[4] + 0.17)
        builder.box(
            "NavigationLight-%s" % tag, (x, 0.15, 2.4),
            (0.070, 0.15, 0.50),
            "RingBlue" if side < 0.0 else "RingGlow",
            bevel=0.006,
        )

        # Deck-edge lamps are deliberately sparse. They highlight the long
        # silhouette without turning the top into a continuous light bar.
        for index, z in enumerate((-7.65, -4.10, -0.45, 3.25, 6.25)):
            shoulder_x = side * 2.12
            builder.box(
                "DeckTaskLight-%s-%02d" % (tag, index),
                (shoulder_x, 2.14, z), (0.20, 0.045, 0.30),
                "RingGlow" if index % 2 == 0 else "RingBlue",
                bevel=0.004,
            )

    # Small, embedded wing lamps on the forward terraces.
    for side in (-1.0, 1.0):
        for index, z in enumerate((6.00, 7.15, 8.20)):
            x = side * (0.80 - index * 0.18)
            builder.box(
                "ForwardDeckLamp-%s-%02d" % ("L" if side < 0.0 else "R", index),
                (x, 1.51 - index * 0.08, z),
                (0.12, 0.040, 0.22),
                "RingGlow" if index != 1 else "RingBlue",
                bevel=0.003,
            )


def create_preview(scene):
    preview = bpy.data.collections.new("PREVIEW")
    scene.collection.children.link(preview)

    camera_data = bpy.data.cameras.new("PreviewCamera")
    camera = bpy.data.objects.new("PreviewCamera", camera_data)
    preview.objects.link(camera)
    camera.location = (-43.0, 22.0, 28.0)
    target = Vector((0.0, -0.2, 0.4))
    forward = (target - camera.location).normalized()
    right = forward.cross(Vector((0.0, 1.0, 0.0))).normalized()
    true_up = right.cross(forward).normalized()
    camera.matrix_world = Matrix.Translation(camera.location) @ Matrix((
        right, true_up, -forward,
    )).transposed().to_4x4()
    camera_data.lens = 55.0
    scene.camera = camera

    def area_light(name, energy, size, color, location):
        data = bpy.data.lights.new(name, "AREA")
        data.energy = energy
        data.shape = "DISK"
        data.size = size
        data.color = color
        obj = bpy.data.objects.new(name, data)
        preview.objects.link(obj)
        obj.location = location
        obj.rotation_euler = (target - obj.location).to_track_quat("-Z", "Y").to_euler()
        return obj

    area_light("Key", 7800.0, 16.0, (0.70, 0.84, 1.0), (-22.0, 28.0, 20.0))
    area_light("Rim", 5200.0, 13.0, (0.30, 0.56, 1.0), (17.0, 7.0, -30.0))
    area_light("Fill", 3600.0, 19.0, (0.70, 0.82, 1.0), (20.0, -7.0, 15.0))

    world = scene.world or bpy.data.worlds.new("World")
    scene.world = world
    world.use_nodes = True
    background = next(
        (node for node in world.node_tree.nodes
         if node.bl_idname == "ShaderNodeBackground"),
        None,
    )
    if background is not None:
        background.inputs["Color"].default_value = (0.0015, 0.003, 0.007, 1.0)
        background.inputs["Strength"].default_value = 0.25

    scene.render.resolution_x = 1600
    scene.render.resolution_y = 900
    scene.render.resolution_percentage = 100
    scene.render.image_settings.file_format = "PNG"
    scene.render.film_transparent = False
    for engine in ("BLENDER_EEVEE_NEXT", "BLENDER_EEVEE"):
        try:
            scene.render.engine = engine
            break
        except TypeError:
            continue
    scene.render.filepath = str(PREVIEW_PATH)
    scene.view_settings.exposure = 0.95
    try:
        scene.view_settings.look = "AgX - Medium High Contrast"
    except TypeError:
        pass


def build_dreadnought():
    clear_scene()
    scene = bpy.context.scene
    scene.unit_settings.system = "METRIC"
    scene.unit_settings.scale_length = 1.0

    collection = bpy.data.collections.new("DREADNOUGHT")
    scene.collection.children.link(collection)
    builder = Builder(collection, make_materials())

    build_main_hull(builder)
    build_dorsal_deck(builder)
    build_superstructures(builder)
    build_top_armament(builder)
    build_bow(builder)
    build_stern(builder)
    build_navigation_lights(builder)

    progress("Joining %d model objects" % len(builder.objects))
    ship = builder.join("SM_Dreadnought_Reforged")
    ship.show_name = False
    ship["variant_id"] = "reforged"
    ship["revision"] = "v2-continuous-hull"
    ship["source_reference"] = "res/星舰1.jpg"
    triangle_count = sum(len(poly.vertices) - 2 for poly in ship.data.polygons)
    dimensions = tuple(round(value, 3) for value in ship.dimensions)
    progress(
        "Model complete: %d vertices, %d triangles, dimensions %s"
        % (len(ship.data.vertices), triangle_count, dimensions)
    )

    create_preview(scene)
    bpy.ops.wm.save_as_mainfile(filepath=str(BLEND_PATH))
    progress("Saved %s" % BLEND_PATH)

    PREVIEW_PATH.parent.mkdir(parents=True, exist_ok=True)
    bpy.ops.render.render(write_still=True)
    progress("Rendered %s" % PREVIEW_PATH)


if __name__ == "__main__":
    build_dreadnought()
