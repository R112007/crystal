"""Rebuild starship 1 as a V5 heavy orbital line battleship.

Run with:
    blender --background --python-exit-code 1 --python blender/build_dreadnought_v4.py

Axes: +X starboard, +Y dorsal, +Z bow.

V5 keeps V4's continuous faceted construction but restores the reference
ship's capital-ship mass: a broader armored core, deep layered broadside,
full-width dorsal terrace, and attached service structures. Every lamp,
turret and armor plate intersects the hull or a structure directly attached
to it. The legacy skin is never opened or overwritten by this script.
"""

import importlib.util
import math
import sys
from pathlib import Path

import bpy
from mathutils import Matrix, Vector


ROOT = Path(__file__).resolve().parents[1]
BLEND_PATH = ROOT / "blender" / "dreadnought.blend"
PREVIEW_PATH = ROOT / "build" / "dreadnought-v5-preview.png"


def load_v2_module():
    module_path = Path(__file__).with_name("build_dreadnought_v2.py")
    spec = importlib.util.spec_from_file_location("dreadnought_v2_tools", module_path)
    module = importlib.util.module_from_spec(spec)
    sys.modules[spec.name] = module
    spec.loader.exec_module(module)
    return module


v2 = load_v2_module()
Builder = v2.Builder
clear_scene = v2.clear_scene
create_material = v2.create_material
progress = v2.progress
loft_rings = v2.loft_rings
chamfer_block = v2.chamfer_block


# z, bottom half-width, bottom Y, waterline half-width, waterline Y,
# maximum half-width, maximum Y, shoulder half-width, shoulder Y,
# deck half-width, deck Y.
#
# The long armored core follows the reference wedge while giving the ship
# enough beam and shoulder depth to read as a heavy capital ship from the side.
HULL_STATIONS = (
    (-11.42, 2.22, -1.60, 3.20, -1.10, 3.76, -0.14, 3.43, 0.64, 3.02, 1.16),
    (-10.30, 2.43, -1.77, 3.55, -1.18, 4.08, -0.13, 3.72, 0.67, 3.27, 1.21),
    (-7.55, 2.56, -1.83, 3.78, -1.20, 4.30, -0.08, 3.88, 0.70, 3.44, 1.24),
    (-3.15, 2.54, -1.79, 3.79, -1.15, 4.31, -0.02, 3.89, 0.73, 3.46, 1.25),
    (2.45, 2.40, -1.68, 3.64, -1.07, 4.15, 0.08, 3.73, 0.80, 3.28, 1.21),
    (5.95, 2.13, -1.52, 3.30, -0.95, 3.75, 0.18, 3.34, 0.86, 2.91, 1.13),
    (8.95, 1.67, -1.26, 2.72, -0.79, 3.11, 0.30, 2.75, 0.92, 2.36, 1.01),
    (11.20, 1.09, -0.95, 1.91, -0.58, 2.20, 0.40, 1.91, 0.92, 1.58, 0.87),
    (13.00, 0.50, -0.55, 0.94, -0.31, 1.07, 0.46, 0.87, 0.81, 0.68, 0.68),
    (14.25, 0.055, -0.12, 0.10, -0.03, 0.13, 0.48, 0.10, 0.56, 0.07, 0.52),
)


def lerp(a, b, amount):
    return a + (b - a) * amount


def interpolate_station(z):
    if z <= HULL_STATIONS[0][0]:
        return HULL_STATIONS[0][1:]
    if z >= HULL_STATIONS[-1][0]:
        return HULL_STATIONS[-1][1:]
    for index in range(len(HULL_STATIONS) - 1):
        first = HULL_STATIONS[index]
        second = HULL_STATIONS[index + 1]
        if first[0] <= z <= second[0]:
            amount = (z - first[0]) / (second[0] - first[0])
            return tuple(
                lerp(a, b, amount)
                for a, b in zip(first[1:], second[1:])
            )
    return HULL_STATIONS[-1][1:]


def hull_profile(station):
    (
        bottom_width, bottom_y,
        waterline_width, waterline_y,
        maximum_width, maximum_y,
        shoulder_width, shoulder_y,
        deck_width, deck_y,
    ) = station
    crown_y = deck_y + max(0.035, deck_width * 0.026)
    return (
        (-bottom_width * 0.56, bottom_y),
        (bottom_width * 0.56, bottom_y),
        (waterline_width, waterline_y),
        (maximum_width, maximum_y),
        (shoulder_width, shoulder_y),
        (deck_width * 0.91, deck_y),
        (deck_width * 0.53, crown_y),
        (0.0, crown_y + 0.03),
        (-deck_width * 0.53, crown_y),
        (-deck_width * 0.91, deck_y),
        (-shoulder_width, shoulder_y),
        (-maximum_width, maximum_y),
        (-waterline_width, waterline_y),
    )


def hull_half_width(z, y):
    """Return the right-side hull X for a height on the faceted surface."""
    profile = hull_profile(interpolate_station(z))
    right = profile[1:7]
    if y <= right[0][1]:
        return right[0][0]
    if y >= right[-1][1]:
        return right[-1][0]
    for index in range(len(right) - 1):
        x0, y0 = right[index]
        x1, y1 = right[index + 1]
        if y0 <= y <= y1:
            amount = (y - y0) / max(1.0e-6, y1 - y0)
            return lerp(x0, x1, amount)
    return right[-1][0]


def make_materials():
    # Slightly lifted armor values keep the panel hierarchy readable under the
    # game's directional light. White and blue emitters are the only accents.
    return {
        "HullBlack": create_material("HullBlack", "11171d", 0.60, 0.48),
        "HullDark": create_material("HullDark", "2a343e", 0.68, 0.38),
        "HullMid": create_material("HullMid", "52616d", 0.73, 0.34),
        "HullLight": create_material("HullLight", "9ba8b2", 0.76, 0.29),
        "HullBlue": create_material("HullBlue", "344f68", 0.64, 0.37),
        "HullSilver": create_material("HullSilver", "c1cbd2", 0.80, 0.24),
        "DeepBlue": create_material("DeepBlue", "18344c", 0.62, 0.41),
        "Trim": create_material("Trim", "0d1217", 0.78, 0.30),
        "Gold": create_material("Gold", "d4dbe0", 0.82, 0.24),
        "Ceramic": create_material("Ceramic", "d8e0e5", 0.30, 0.28),
        "CargoOrange": create_material("CargoOrange", "f6faff", 0.08, 0.24, 0.42),
        "WarmWindow": create_material("WarmWindow", "eef7ff", 0.06, 0.22, 0.62),
        "HotWindow": create_material("HotWindow", "ffffff", 0.05, 0.20, 0.72),
        "TopLight": create_material("TopLight", "8b98a3", 0.22, 0.34),
        "RingGlow": create_material("RingGlow", "eef8ff", 0.08, 0.22, 0.55),
        "RingBlue": create_material("RingBlue", "43b9ff", 0.08, 0.20, 0.82),
        "EngineCyan": create_material("EngineCyan", "62c9ff", 0.08, 0.20, 1.75),
        "EngineCore": create_material("EngineCore", "efffff", 0.03, 0.15, 2.05),
        "PlasmaBlue": create_material("PlasmaBlue", "79d8ff", 0.05, 0.18, 1.82),
    }


def armor_ring(width, bottom, top, chamfer=0.09):
    chamfer = min(chamfer, width * 0.17, max(0.02, (top - bottom) * 0.24))
    return (
        (-width * 0.80, bottom),
        (width * 0.80, bottom),
        (width, bottom + chamfer),
        (width, top - chamfer),
        (width * 0.72, top),
        (0.0, top + 0.035),
        (-width * 0.72, top),
        (-width, top - chamfer),
        (-width, bottom + chamfer),
    )


def lofted_armor(builder, name, stations, material, bevel=0.018):
    rings = tuple(
        (z, armor_ring(width, bottom, top, chamfer))
        for z, width, bottom, top, chamfer in stations
    )
    return loft_rings(builder, name, rings, material, bevel=bevel)


def hull_band(builder, name, side, z0, z1, y0, y1, material,
              outward, thickness, bevel=0.010):
    """A tapered armor band that follows the hull's real faceted surface."""
    stations = []
    samples = 8
    for index in range(samples + 1):
        z = lerp(z0, z1, index / samples)
        outer0 = side * (hull_half_width(z, y0) + outward)
        outer1 = side * (hull_half_width(z, y1) + outward)
        inner0 = outer0 - side * thickness
        inner1 = outer1 - side * thickness
        stations.append((z, (
            (outer0, y0),
            (outer1, y1),
            (inner1, y1),
            (inner0, y0),
        )))
    return loft_rings(builder, name, tuple(stations), material, bevel=bevel)


def side_plate(builder, name, side, z0, z1, y0, y1, material,
               outward=0.022, thickness=0.16, bevel=0.008):
    return hull_band(
        builder, name, side, z0, z1, y0, y1, material,
        outward, thickness, bevel,
    )


def side_light(builder, name, side, z, y, width, height, material):
    x = side * (hull_half_width(z, y) + 0.038)
    builder.box(
        name, (x, y, z), (0.052, height, width),
        material, bevel=0.003,
    )


def deck_panel(builder, name, x, z, width, length, material,
               top=1.455, thickness=0.075, bevel=0.008):
    builder.box(
        name, (x, top, z), (width, thickness, length),
        material, bevel=bevel,
    )


def bridge_windows(builder, name, side, x, y, z0, z1, count, step=3):
    for index in range(count):
        z = lerp(z0, z1, (index + 0.5) / count)
        builder.box(
            "%s-%02d" % (name, index),
            (side * x, y, z), (0.050, 0.085, 0.18),
            "RingBlue" if index % step == 1 else "HotWindow",
            bevel=0.003,
        )


def build_main_hull(builder):
    progress("V5: building broad faceted primary hull")
    rings = tuple(
        (station[0], hull_profile(station[1:]))
        for station in HULL_STATIONS
    )
    loft_rings(builder, "Hull_ContinuousWedge", rings, "HullDark", 0.023)

    # The dark ventral blade is slightly inset from the main hull but shares
    # the same stations, so it reads as keel structure rather than a component
    # suspended underneath the ship.
    lower = []
    for z, *values in HULL_STATIONS:
        bottom_width = values[0]
        bottom_y = values[1]
        waterline_width = values[2]
        waterline_y = values[3]
        lower.append((z, (
            (-bottom_width * 0.60, bottom_y - 0.09),
            (bottom_width * 0.60, bottom_y - 0.09),
            (bottom_width * 0.98, bottom_y + 0.19),
            (waterline_width * 0.96, waterline_y),
            (-waterline_width * 0.96, waterline_y),
            (-bottom_width * 0.98, bottom_y + 0.19),
        )))
    loft_rings(builder, "Hull_VentralBlade", tuple(lower), "HullBlack", 0.017)

    for side in (-1.0, 1.0):
        tag = "L" if side < 0.0 else "R"

        # Deep sponsons follow the faceted hull and create the layered
        # broadside mass visible in the cinematic reference.
        for index, (z0, z1, y0, y1, width, depth, material) in enumerate((
            (-10.35, -5.80, -0.92, 0.42, 0.58, 0.70, "HullDark"),
            (-5.52, -0.25, -0.94, 0.46, 0.68, 0.82, "HullMid"),
            (0.05, 4.85, -0.88, 0.43, 0.64, 0.78, "HullDark"),
            (5.12, 8.70, -0.76, 0.36, 0.50, 0.64, "HullMid"),
        )):
            side_plate(
                builder, "BroadsideSponson-%s-%02d" % (tag, index),
                side, z0, z1, y0, y1, material,
                outward=0.046 + width * 0.08, thickness=depth, bevel=0.018,
            )
            mid_z = (z0 + z1) * 0.5
            housing_x = side * (hull_half_width(mid_z, -0.24) + width * 0.54)
            chamfer_block(
                builder, "SponsonHousing-%s-%02d" % (tag, index),
                (housing_x, -0.24, mid_z),
                width * 0.68, (z1 - z0) * 0.86, 0.92,
                "HullDark" if index % 2 else "HullBlue",
                chamfer=0.13, top_scale=0.78, bevel=0.016,
            )
            builder.box(
                "SponsonRail-%s-%02d" % (tag, index),
                (housing_x + side * width * 0.26, 0.16, mid_z),
                (0.085, 0.075, (z1 - z0) * 0.64),
                "HullSilver", bevel=0.004,
            )

        # Three continuous belts provide the broadside's primary hierarchy.
        for index, (z0, z1, y0, y1, material, outward) in enumerate((
            (-10.80, 10.35, -1.54, -0.76, "HullBlack", 0.030),
            (-10.58, 10.88, -0.73, 0.43, "HullMid", 0.048),
            (-9.88, 9.55, 0.48, 1.11, "HullBlue", 0.038),
        )):
            side_plate(
                builder, "ContinuousArmorBelt-%s-%02d" % (tag, index),
                side, z0, z1, y0, y1, material,
                outward=outward, thickness=0.42, bevel=0.012,
            )

        # Longer secondary plates subtly overlap the belts. Their small outward
        # offset keeps them attached to the hull and avoids V3's pasted-on boxes.
        for index, (z0, z1, y0, y1, material) in enumerate((
            (-9.85, -3.70, -0.51, 0.29, "HullDark"),
            (-3.42, 3.35, -0.52, 0.31, "HullMid"),
            (3.65, 9.20, -0.43, 0.25, "HullDark"),
            (-8.70, 0.15, 0.62, 1.08, "HullMid"),
            (0.45, 7.85, 0.58, 1.02, "HullDark"),
        )):
            side_plate(
                builder, "OverlapArmor-%s-%02d" % (tag, index), side,
                z0, z1, y0, y1, material,
                outward=0.070, thickness=0.26, bevel=0.009,
            )

        # Recessed structural seams run vertically across the belts.
        for index, z in enumerate((-9.65, -6.55, -3.15, 0.55, 3.95, 7.30)):
            side_plate(
                builder, "HullSeam-%s-%02d" % (tag, index), side,
                z - 0.040, z + 0.040, -1.51, 1.08, "Trim",
                outward=0.091, thickness=0.18, bevel=0.002,
            )

        # Low casemates and sensor housings grow directly from the mid belt.
        for index, (z, length, material) in enumerate((
            (-7.65, 1.35, "HullMid"),
            (-1.15, 1.55, "HullDark"),
            (4.75, 1.25, "HullMid"),
        )):
            x = side * (hull_half_width(z, -0.16) + 0.16)
            chamfer_block(
                builder, "BroadsideCasemate-%s-%02d" % (tag, index),
                (x, -0.12, z), 0.34, length, 0.58,
                material, chamfer=0.08, top_scale=0.82, bevel=0.014,
            )
            for barrel in (-0.13, 0.13):
                builder.cylinder(
                    "CasemateGun-%s-%02d-%s" % (
                        tag, index, "A" if barrel < 0.0 else "B"),
                    (side * (abs(x) + 0.25), -0.12 + barrel, z + 0.30),
                    0.043, 0.63, "HullSilver", segments=12,
                    rotation=(math.pi * 0.5, 0.0, 0.0), bevel=0.003,
                )

        # Flush white/blue navigation lamps sit on the hull skin. They are
        # narrow and below the deck so the bridge tiers remain readable.
        for index, z in enumerate((-9.45, -7.55, -5.35, -2.25, 0.75, 3.45, 6.15, 8.45)):
            side_light(
                builder, "HullLamp-%s-%02d" % (tag, index), side,
                z, 0.27, 0.22, 0.080,
                "RingBlue" if index % 4 == 2 else "RingGlow",
            )
            if index < 7:
                side_light(
                    builder, "LowerLamp-%s-%02d" % (tag, index), side,
                    z + 0.22, -0.92, 0.34, 0.050, "DeepBlue",
                )

        # Thin integrated conduit run, backed by a dark recess.
        side_plate(
            builder, "ConduitRecess-%s" % tag, side,
            -9.95, 8.85, 0.38, 0.44, "Trim",
            outward=0.083, thickness=0.13, bevel=0.002,
        )
        side_plate(
            builder, "Conduit-%s" % tag, side,
            -9.80, 8.65, 0.395, 0.425, "HullSilver",
            outward=0.090, thickness=0.10, bevel=0.002,
        )


def build_dorsal_deck(builder):
    progress("V5: building full-width dorsal terrace")
    lofted_armor(builder, "Deck_MainArmoredTerrace", (
        (-10.55, 2.86, 1.15, 1.53, 0.12),
        (-8.45, 3.20, 1.19, 1.58, 0.13),
        (-4.80, 3.36, 1.19, 1.60, 0.13),
        (0.30, 3.32, 1.17, 1.59, 0.13),
        (4.80, 3.05, 1.11, 1.54, 0.12),
        (8.15, 2.52, 0.99, 1.43, 0.10),
        (10.65, 1.64, 0.80, 1.23, 0.08),
        (12.55, 0.71, 0.57, 0.92, 0.06),
    ), "HullMid", 0.020)

    lofted_armor(builder, "Deck_RaisedSpine", (
        (-9.85, 1.56, 1.51, 1.82, 0.09),
        (-7.70, 1.88, 1.53, 1.90, 0.10),
        (-3.80, 1.96, 1.54, 1.92, 0.10),
        (0.65, 1.79, 1.53, 1.88, 0.10),
        (4.20, 1.48, 1.48, 1.80, 0.09),
        (7.40, 0.94, 1.33, 1.60, 0.07),
        (9.65, 0.41, 1.00, 1.19, 0.05),
    ), "HullDark", 0.016)

    # Broad shallow panels break up the deck without forming a second miniature
    # skyline. Every plate intersects the terrace/raised spine.
    panel_rows = (
        (-9.20, -6.55, 1.14, 1.90),
        (-6.28, -3.35, 1.10, 2.03),
        (-3.10, 0.35, 1.06, 1.96),
        (0.62, 3.65, 0.99, 1.78),
        (3.88, 6.70, 0.91, 1.59),
        (6.95, 9.50, 0.77, 1.45),
    )
    for side in (-1.0, 1.0):
        tag = "L" if side < 0.0 else "R"
        for index, (z0, z1, x, width) in enumerate(panel_rows):
            deck_panel(
                builder, "DeckArmorPanel-%s-%02d" % (tag, index),
                side * x, (z0 + z1) * 0.5, width, z1 - z0 - 0.12,
                "HullBlue" if index % 3 == 0 else
                "HullMid" if index % 3 == 1 else "HullDark",
            )

    for index, z in enumerate((-9.38, -6.45, -3.02, 0.45, 3.80, 6.90, 9.55)):
        builder.box(
            "DeckSeam-%02d" % index, (0.0, 1.508, z),
            (6.14 if z < 4.0 else 4.28, 0.050, 0.060),
            "Trim", bevel=0.002,
        )

    for side in (-1.0, 1.0):
        tag = "L" if side < 0.0 else "R"
        for index, (z0, z1) in enumerate((
            (-9.15, -5.85), (-5.58, -2.15), (-1.88, 1.75), (2.04, 5.35),
            (5.62, 8.75),
        )):
            builder.box(
                "DeckEdgeRail-%s-%02d" % (tag, index),
                (side * (2.84 - index * 0.22), 1.625, (z0 + z1) * 0.5),
                (0.070, 0.085, z1 - z0), "HullSilver", bevel=0.004,
            )

    # A few low, useful deck systems add scale without crowding the armament.
    for side in (-1.0, 1.0):
        tag = "L" if side < 0.0 else "R"
        for index, (z, x, length) in enumerate((
            (-8.70, 2.15, 1.08), (-5.10, 2.39, 0.92),
            (-1.25, 2.28, 1.12), (2.70, 2.14, 0.88),
            (6.15, 1.72, 0.74),
        )):
            chamfer_block(
                builder, "DeckService-%s-%02d" % (tag, index),
                (side * x, 1.62, z), 0.46, length, 0.18,
                "HullDark" if index % 2 else "HullMid",
                chamfer=0.055, top_scale=0.82, bevel=0.008,
            )
            builder.box(
                "DeckServiceCap-%s-%02d" % (tag, index),
                (side * x, 1.718, z),
                (0.30, 0.040, length * 0.72), "Trim", bevel=0.002,
            )


def build_superstructures(builder):
    progress("V5: building integrated command citadel")

    # Aft command island: each tier has a tapered planar footprint and overlaps
    # the tier beneath. The result is one continuous mass, not stacked toy blocks.
    lofted_armor(builder, "AftCommand_Base", (
        (-8.72, 2.12, 1.48, 1.98, 0.13),
        (-8.15, 2.48, 1.50, 2.06, 0.14),
        (-4.40, 2.42, 1.50, 2.05, 0.14),
        (-3.48, 1.72, 1.48, 1.87, 0.11),
    ), "HullMid", 0.024)
    lofted_armor(builder, "AftCommand_Tower", (
        (-7.92, 1.52, 1.96, 2.43, 0.12),
        (-7.38, 1.82, 1.98, 2.52, 0.13),
        (-4.78, 1.74, 1.98, 2.50, 0.12),
        (-4.10, 1.18, 1.94, 2.28, 0.09),
    ), "HullDark", 0.022)
    lofted_armor(builder, "AftCommand_Bridge", (
        (-7.28, 0.98, 2.42, 2.74, 0.08),
        (-6.86, 1.18, 2.44, 2.90, 0.09),
        (-5.18, 1.10, 2.44, 2.86, 0.08),
        (-4.66, 0.72, 2.36, 2.61, 0.06),
    ), "HullLight", 0.018)
    lofted_armor(builder, "AftCommand_Cap", (
        (-6.75, 0.72, 2.86, 3.00, 0.05),
        (-6.44, 0.88, 2.88, 3.06, 0.06),
        (-5.62, 0.84, 2.88, 3.02, 0.05),
        (-5.30, 0.56, 2.80, 2.92, 0.04),
    ), "HullDark", 0.013)

    # Broad, low sensor wings merge into the base tier.
    for side in (-1.0, 1.0):
        tag = "L" if side < 0.0 else "R"
        # Compact outboard housings anchor the sensor wings to the command
        # base. V5 intentionally has no near-centre armor loft here.
        chamfer_block(
            builder, "AftSensorWingBody-%s" % tag,
            (side * 2.92, 1.72, -6.12), 1.28, 3.16, 0.32,
            "HullMid", chamfer=0.12, top_scale=0.82, bevel=0.014,
        )
        builder.box(
            "AftSensorWingTop-%s" % tag,
            (side * 2.92, 1.905, -6.12),
            (0.92, 0.060, 2.42), "HullDark", bevel=0.006,
        )

        bridge_windows(
            builder, "BridgeWindow-%s" % tag, side,
            1.205, 2.69, -6.62, -5.20, 8, step=3,
        )
        bridge_windows(
            builder, "TowerWindow-%s" % tag, side,
            1.845, 2.28, -7.18, -4.72, 9, step=4,
        )

        # Navigation and approach lamps are small skin-mounted rectangles.
        for index, (z, y, material) in enumerate((
            (-7.42, 2.10, "RingBlue"),
            (-6.92, 2.10, "RingGlow"),
            (-4.52, 2.05, "RingBlue"),
        )):
            builder.box(
                "BridgeLamp-%s-%02d" % (tag, index),
                (side * 2.08, y, z), (0.050, 0.070, 0.17),
                material, bevel=0.002,
            )

    builder.box(
        "BridgeFrontGlazing", (0.0, 2.68, -4.635),
        (1.82, 0.115, 0.045), "WarmWindow", bevel=0.004,
    )
    builder.box(
        "BridgeAftGlazing", (0.0, 2.69, -7.275),
        (1.54, 0.105, 0.040), "RingBlue", bevel=0.003,
    )

    # Side cheeks overlap both the command tower and the dorsal terrace.
    for side in (-1.0, 1.0):
        tag = "L" if side < 0.0 else "R"
        for index, (z, width, bottom, top) in enumerate((
            (-7.20, 0.42, 1.50, 2.10),
            (-6.45, 0.52, 1.56, 2.32),
            (-5.28, 0.48, 1.54, 2.23),
        )):
            chamfer_block(
                builder, "CommandCheek-%s-%02d" % (tag, index),
                (side * 2.46, (bottom + top) * 0.5, z),
                width, 0.92, top - bottom,
                "HullBlue" if index == 1 else "HullDark",
                chamfer=0.09, top_scale=0.76, bevel=0.012,
            )

    # Shortened mast with a broad cap; all segments overlap the bridge roof.
    builder.cylinder(
        "CommandMastBase", (0.0, 3.19, -6.18),
        0.16, 0.38, "HullDark", segments=16, bevel=0.012,
    )
    builder.cylinder(
        "CommandMast", (0.0, 3.48, -6.18),
        0.070, 0.76, "HullMid", segments=14, bevel=0.006,
    )
    builder.box(
        "CommandMastCap", (0.0, 3.87, -6.18),
        (0.90, 0.085, 0.18), "HullSilver", bevel=0.008,
    )
    builder.box(
        "CommandMastLamp", (0.0, 3.91, -6.18),
        (0.19, 0.055, 0.065), "RingGlow", bevel=0.003,
    )

    # Midship fire-control island. It is lower, narrower and set behind the
    # forward turret rows so both bridge and armament silhouettes stay distinct.
    lofted_armor(builder, "MidFireControl_Base", (
        (-2.10, 1.42, 1.49, 1.86, 0.09),
        (-1.55, 1.67, 1.50, 1.96, 0.10),
        (1.22, 1.58, 1.50, 1.93, 0.09),
        (1.86, 1.08, 1.48, 1.78, 0.07),
    ), "HullDark", 0.018)
    lofted_armor(builder, "MidFireControl_Bridge", (
        (-1.48, 0.76, 1.90, 2.14, 0.06),
        (-1.08, 0.94, 1.92, 2.27, 0.07),
        (0.54, 0.88, 1.92, 2.24, 0.06),
        (0.92, 0.52, 1.86, 2.06, 0.04),
    ), "HullMid", 0.014)
    for side in (-1.0, 1.0):
        bridge_windows(
            builder, "MidBridgeWindow-%s" % ("L" if side < 0.0 else "R"),
            side, 0.925, 2.09, -1.32, 0.70, 5, step=2,
        )
    builder.box(
        "MidBridgeFront", (0.0, 2.08, 0.945),
        (1.34, 0.085, 0.040), "WarmWindow", bevel=0.003,
    )
    builder.cylinder(
        "MidSensorPost", (0.0, 2.28, -0.28),
        0.052, 0.28, "HullDark", segments=12, bevel=0.005,
    )
    builder.box(
        "MidSensor", (0.0, 2.46, -0.28),
        (0.50, 0.080, 0.14), "HullSilver", bevel=0.006,
    )


def heavy_turret(builder, name, x, z, scale, base_y, facing=1.0):
    """Build a low twin turret with sloped housing and connected barrels."""
    builder.cylinder(
        "%s-Barbette" % name, (x, base_y + 0.075, z),
        0.66 * scale, 0.16, "HullDark", segments=24, bevel=0.012,
    )
    chamfer_block(
        builder, "%s-Housing" % name,
        (x, base_y + 0.31, z),
        1.38 * scale, 1.52 * scale, 0.34 * scale,
        "HullMid", chamfer=0.17 * scale, top_scale=0.69, bevel=0.014,
    )
    chamfer_block(
        builder, "%s-Mantlet" % name,
        (x, base_y + 0.37, z + facing * 0.52 * scale),
        1.02 * scale, 0.76 * scale, 0.25 * scale,
        "HullLight", chamfer=0.12 * scale, top_scale=0.74, bevel=0.010,
    )
    # A shallow armored roof gives the turret a faceted, manufactured plan.
    chamfer_block(
        builder, "%s-Roof" % name,
        (x, base_y + 0.53, z),
        0.92 * scale, 1.04 * scale, 0.09,
        "HullDark", chamfer=0.10 * scale, top_scale=0.74, bevel=0.006,
    )
    for offset in (-0.22, 0.22):
        tag = "A" if offset < 0.0 else "B"
        builder.box(
            "%s-Barrel-%s" % (name, tag),
            (x + offset * scale, base_y + 0.38, z + facing * 1.55 * scale),
            (0.072 * scale, 0.072 * scale, 2.03 * scale),
            "HullSilver", bevel=0.004,
        )
        builder.box(
            "%s-Sleeve-%s" % (name, tag),
            (x + offset * scale, base_y + 0.38, z + facing * 0.86 * scale),
            (0.155 * scale, 0.155 * scale, 0.54 * scale),
            "HullDark", bevel=0.006,
        )
        builder.box(
            "%s-Muzzle-%s" % (name, tag),
            (x + offset * scale, base_y + 0.38, z + facing * 2.55 * scale),
            (0.125 * scale, 0.125 * scale, 0.28 * scale),
            "Trim", bevel=0.004,
        )


def build_armament(builder):
    progress("V5: building integrated main batteries")
    # Two staggered forward rows, then one stern battery. Offsets keep every
    # barrel clear of the next turret's arc.
    heavy_turret(builder, "TurretA", -1.48, 7.42, 0.78, 1.52)
    heavy_turret(builder, "TurretB", 1.48, 7.42, 0.78, 1.52)
    heavy_turret(builder, "TurretC", -1.80, 4.92, 0.90, 1.52)
    heavy_turret(builder, "TurretD", 1.80, 4.92, 0.90, 1.52)
    heavy_turret(builder, "TurretE", 0.0, -10.55, 0.84, 1.50, facing=-1.0)

    # Close-in mounts are small and recessed into the deck shoulders.
    for index, (side, z) in enumerate((
        (-1.0, -8.70), (1.0, -8.70),
        (-1.0, -1.90), (1.0, -1.90),
        (-1.0, 2.80), (1.0, 2.80),
        (-1.0, 8.55), (1.0, 8.55),
    )):
        x = side * (2.78 if abs(z) < 7.0 else 2.00)
        chamfer_block(
            builder, "CIWS-%02d" % index, (x, 1.66, z),
            0.48, 0.58, 0.20, "HullDark",
            chamfer=0.085, top_scale=0.70, bevel=0.008,
        )
        builder.cylinder(
            "CIWSBarrel-%02d" % index, (x, 1.76, z + 0.36),
            0.038, 0.50, "HullSilver", segments=10,
            rotation=(math.pi * 0.5, 0.0, 0.0), bevel=0.002,
        )

    # Tight task lamps mark the deck edges without lighting the entire saucer.
    for side in (-1.0, 1.0):
        tag = "L" if side < 0.0 else "R"
        for index, z in enumerate((-9.20, -5.20, -1.15, 3.10, 7.25, 10.05)):
            builder.box(
                "DeckTaskLamp-%s-%02d" % (tag, index),
                (side * (2.76 - max(0.0, z - 5.0) * 0.18), 1.655, z),
                (0.13, 0.042, 0.18),
                "RingBlue" if index % 3 == 1 else "RingGlow",
                bevel=0.002,
            )


def build_bow_and_keel(builder):
    progress("V5: building tapered prow and ventral details")
    for side in (-1.0, 1.0):
        tag = "L" if side < 0.0 else "R"
        for index, (z0, z1, y0, y1, material, outward) in enumerate((
            (6.20, 10.55, 0.20, 0.92, "HullMid", 0.060),
            (7.30, 11.95, -0.76, 0.12, "HullDark", 0.054),
            (8.55, 13.45, 0.38, 0.77, "HullLight", 0.045),
        )):
            side_plate(
                builder, "ProwArmor-%s-%02d" % (tag, index), side,
                z0, z1, y0, y1, material,
                outward=outward, thickness=0.24, bevel=0.012,
            )

        for index, (z, y, material) in enumerate((
            (8.20, 0.23, "RingGlow"),
            (9.70, 0.23, "RingBlue"),
            (11.25, 0.15, "RingGlow"),
            (12.50, 0.08, "RingBlue"),
        )):
            side_light(
                builder, "ProwLamp-%s-%02d" % (tag, index), side,
                z, y, 0.18, 0.050, material,
            )

    # Recessed central prow trench with two continuous rails.
    builder.box(
        "ProwRailRecess", (0.0, 1.10, 10.35),
        (0.52, 0.10, 6.15), "Trim", bevel=0.005,
    )
    for side in (-1.0, 1.0):
        builder.box(
            "ProwRail-%s" % ("L" if side < 0.0 else "R"),
            (side * 0.22, 1.155, 10.25),
            (0.10, 0.13, 5.75), "HullSilver", bevel=0.006,
        )

    # Ventral emitter housing intersects the keel and follows the taper.
    lofted_armor(builder, "VentralSensorHousing", (
        (-2.05, 1.15, -1.86, -1.56, 0.06),
        (-0.55, 1.45, -1.94, -1.52, 0.07),
        (2.10, 1.30, -1.82, -1.45, 0.06),
        (4.00, 0.78, -1.48, -1.20, 0.04),
    ), "HullDark", 0.014)
    for index in range(5):
        builder.box(
            "VentralSensorLens-%02d" % index,
            (0.0, -1.858 + index * 0.014, -0.96 + index * 0.62),
            (0.74, 0.040, 0.25),
            "RingBlue" if index % 2 == 0 else "RingGlow",
            bevel=0.004,
        )


def build_stern(builder):
    progress("V5: building stern engine bank")
    lofted_armor(builder, "SternEngineBlock", (
        (-10.45, 3.25, -1.72, 1.16, 0.13),
        (-11.05, 3.18, -1.90, 1.01, 0.12),
        (-11.42, 2.88, -2.16, 0.76, 0.11),
    ), "HullDark", 0.025)
    builder.box(
        "SternUpperArmor", (0.0, 0.74, -11.20),
        (5.42, 0.52, 1.18), "HullMid", bevel=0.045,
    )
    builder.box(
        "SternLowerArmor", (0.0, -2.18, -11.23),
        (4.98, 0.42, 1.12), "HullBlack", bevel=0.035,
    )

    # These coordinates match the fire particles in SpaceFleetRenderer.
    for tag, x in (("L", -2.898), ("R", 2.898)):
        for row, y in enumerate((-2.70, -1.80)):
            builder.box(
                "EngineHousing-%s-%d" % (tag, row),
                (x, y, -11.20), (1.52, 0.82, 1.22),
                "HullMid", bevel=0.055,
            )
            builder.cylinder(
                "EngineBell-%s-%d" % (tag, row),
                (x, y, -11.18), 0.67, 0.90, "HullDark",
                segments=32, bevel=0.018, radius_top=0.50,
            )
            builder.cylinder(
                "EngineInner-%s-%d" % (tag, row),
                (x, y, -11.50), 0.52, 0.12, "HullBlack",
                segments=32, bevel=0.006,
            )
            builder.torus_z(
                "EngineGlowRing-%s-%d" % (tag, row),
                (x, y, -11.565), 0.43, 0.040,
                "EngineCyan", major_segments=40, minor_segments=6,
            )
            builder.cylinder(
                "EngineCore-%s-%d" % (tag, row),
                (x, y, -11.552), 0.28, 0.075, "EngineCore",
                segments=32, bevel=0.0,
            )

    for index in range(11):
        x = -2.05 + index * 0.41
        builder.box(
            "SternRadiator-%02d" % index, (x, 0.52, -11.47),
            (0.13, 0.42, 0.66), "HullBlue" if index % 3 else "HullSilver",
            bevel=0.006,
        )


def create_preview(scene):
    preview = bpy.data.collections.new("PREVIEW")
    scene.collection.children.link(preview)

    camera_data = bpy.data.cameras.new("PreviewCamera")
    camera = bpy.data.objects.new("PreviewCamera", camera_data)
    preview.objects.link(camera)
    camera.location = (-46.0, 25.0, 33.0)
    target = Vector((0.0, 0.20, 0.45))
    forward = (target - camera.location).normalized()
    right = forward.cross(Vector((0.0, 1.0, 0.0))).normalized()
    true_up = right.cross(forward).normalized()
    camera.matrix_world = Matrix.Translation(camera.location) @ Matrix((
        right, true_up, -forward,
    )).transposed().to_4x4()
    camera_data.lens = 54.0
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

    area_light("Key", 13500.0, 18.0, (0.82, 0.90, 1.0), (-24.0, 30.0, 20.0))
    area_light("Fill", 10500.0, 22.0, (0.70, 0.84, 1.0), (24.0, 7.0, 12.0))
    area_light("Rim", 7600.0, 15.0, (0.38, 0.62, 1.0), (10.0, 13.0, -31.0))
    area_light("KeelFill", 5400.0, 20.0, (0.48, 0.64, 0.88), (3.0, -22.0, 9.0))

    world = scene.world or bpy.data.worlds.new("World")
    scene.world = world
    world.use_nodes = True
    background = next(
        (node for node in world.node_tree.nodes
         if node.bl_idname == "ShaderNodeBackground"),
        None,
    )
    if background is not None:
        background.inputs["Color"].default_value = (0.0018, 0.0032, 0.007, 1.0)
        background.inputs["Strength"].default_value = 0.34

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
    scene.view_settings.exposure = 0.82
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
    build_armament(builder)
    build_bow_and_keel(builder)
    build_stern(builder)

    progress("V5: joining %d model objects" % len(builder.objects))
    ship = builder.join("SM_Dreadnought_Reforged")
    ship.show_name = False
    ship["variant_id"] = "reforged"
    ship["revision"] = "v5-broad-layered-battleship"
    ship["source_reference"] = "res/星舰1.jpg"
    triangle_count = sum(len(poly.vertices) - 2 for poly in ship.data.polygons)
    dimensions = tuple(round(value, 3) for value in ship.dimensions)
    progress(
        "V5 complete: %d vertices, %d triangles, dimensions %s"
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
