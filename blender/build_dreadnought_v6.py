"""Rebuild starship 1 as a V6 layered orbital battleship.

Run with:
    blender --background --python-exit-code 1 --python blender/build_dreadnought_v6.py

Axes: +X starboard, +Y dorsal, +Z bow.

V6 replaces the smooth V5 silhouette with a broad, stepped capital-ship mass.
The design is driven by the cinematic reference: a continuous faceted hull,
a deep armored broadside, a full-width layered deck, a large aft command
citadel, two smaller fire-control islands, and visibly embedded weapon bays.
Every added structure intersects the hull, a deck terrace, or a directly
connected armor belt. The legacy skin is never opened by this script.
"""

import importlib.util
import math
import sys
from pathlib import Path

import bpy
from mathutils import Matrix, Vector


ROOT = Path(__file__).resolve().parents[1]
BLEND_PATH = ROOT / "blender" / "dreadnought.blend"
PREVIEW_PATH = ROOT / "build" / "dreadnought-v6-preview.png"


def load_tools():
    module_path = Path(__file__).with_name("build_dreadnought_v2.py")
    spec = importlib.util.spec_from_file_location("dreadnought_v6_tools", module_path)
    module = importlib.util.module_from_spec(spec)
    sys.modules[spec.name] = module
    spec.loader.exec_module(module)
    return module


tools = load_tools()
Builder = tools.Builder
clear_scene = tools.clear_scene
create_material = tools.create_material
progress = tools.progress
loft_rings = tools.loft_rings
chamfer_block = tools.chamfer_block


# z, bottom half-width, bottom Y, waterline half-width, waterline Y,
# maximum half-width, maximum Y, shoulder half-width, shoulder Y,
# deck half-width, deck Y.
#
# The aft two-thirds carry most of the beam and depth. The bow keeps the
# reference image's long converging wedge instead of tapering early.
HULL_STATIONS = (
    (-11.25, 2.46, -2.12, 3.60, -1.54, 4.70, -0.34, 4.42, 0.60, 3.32, 1.12),
    (-9.75, 2.72, -2.24, 3.96, -1.65, 5.02, -0.30, 4.76, 0.66, 3.58, 1.18),
    (-6.70, 2.86, -2.30, 4.12, -1.68, 5.18, -0.26, 4.91, 0.71, 3.72, 1.21),
    (-3.20, 2.83, -2.25, 4.08, -1.63, 5.14, -0.20, 4.87, 0.76, 3.68, 1.20),
    (-0.10, 2.70, -2.14, 3.94, -1.55, 4.98, -0.12, 4.71, 0.81, 3.53, 1.18),
    (3.15, 2.46, -1.98, 3.66, -1.42, 4.66, -0.02, 4.42, 0.85, 3.30, 1.14),
    (5.95, 2.14, -1.78, 3.27, -1.26, 4.18, 0.08, 3.97, 0.88, 2.96, 1.08),
    (8.30, 1.76, -1.53, 2.76, -1.04, 3.55, 0.19, 3.36, 0.90, 2.48, 0.98),
    (10.30, 1.30, -1.20, 2.08, -0.78, 2.70, 0.30, 2.56, 0.89, 1.86, 0.84),
    (12.10, 0.80, -0.79, 1.31, -0.48, 1.72, 0.39, 1.64, 0.82, 1.16, 0.66),
    (13.45, 0.31, -0.36, 0.51, -0.19, 0.68, 0.45, 0.66, 0.68, 0.45, 0.49),
    (14.55, 0.045, -0.08, 0.070, -0.03, 0.095, 0.47, 0.090, 0.52, 0.060, 0.43),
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
            amount = (z - first[0]) / max(1.0e-6, second[0] - first[0])
            return tuple(lerp(a, b, amount) for a, b in zip(first[1:], second[1:]))
    return HULL_STATIONS[-1][1:]


def hull_profile(station):
    (
        bottom_width, bottom_y,
        waterline_width, waterline_y,
        maximum_width, maximum_y,
        shoulder_width, shoulder_y,
        deck_width, deck_y,
    ) = station
    crown_y = deck_y + max(0.042, deck_width * 0.030)
    return (
        (-bottom_width * 0.56, bottom_y),
        (bottom_width * 0.56, bottom_y),
        (waterline_width, waterline_y),
        (maximum_width, maximum_y),
        (shoulder_width, shoulder_y),
        (deck_width * 0.93, deck_y),
        (deck_width * 0.54, crown_y),
        (0.0, crown_y + 0.035),
        (-deck_width * 0.54, crown_y),
        (-deck_width * 0.93, deck_y),
        (-shoulder_width, shoulder_y),
        (-maximum_width, maximum_y),
        (-waterline_width, waterline_y),
    )


def hull_half_width(z, y):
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
            factor = (y - y0) / max(1.0e-6, y1 - y0)
            return lerp(x0, x1, factor)
    return right[-1][0]


def make_materials():
    return {
        "HullBlack": create_material("HullBlack", "0b1015", 0.62, 0.52),
        "HullDark": create_material("HullDark", "1c2730", 0.70, 0.40),
        "HullMid": create_material("HullMid", "45545f", 0.74, 0.35),
        "HullLight": create_material("HullLight", "7d8b95", 0.76, 0.30),
        "HullBlue": create_material("HullBlue", "2c4b63", 0.66, 0.37),
        "HullSilver": create_material("HullSilver", "b9c5ce", 0.82, 0.24),
        "DeepBlue": create_material("DeepBlue", "132b40", 0.62, 0.42),
        "Trim": create_material("Trim", "090d11", 0.78, 0.31),
        "Gold": create_material("Gold", "d1d9df", 0.84, 0.24),
        "Ceramic": create_material("Ceramic", "d8e1e7", 0.28, 0.27),
        "CargoOrange": create_material("CargoOrange", "f7fbff", 0.08, 0.24, 0.40),
        "WarmWindow": create_material("WarmWindow", "eef8ff", 0.06, 0.22, 0.58),
        "HotWindow": create_material("HotWindow", "ffffff", 0.04, 0.20, 0.72),
        "TopLight": create_material("TopLight", "78858f", 0.22, 0.34),
        "RingGlow": create_material("RingGlow", "edf8ff", 0.08, 0.22, 0.60),
        "RingBlue": create_material("RingBlue", "43b9ff", 0.08, 0.20, 0.82),
        "EngineCyan": create_material("EngineCyan", "62c9ff", 0.08, 0.20, 1.65),
        "EngineCore": create_material("EngineCore", "efffff", 0.03, 0.15, 1.95),
        "PlasmaBlue": create_material("PlasmaBlue", "79d8ff", 0.05, 0.18, 1.72),
    }


def armor_ring(width, bottom, top, chamfer=0.09):
    chamfer = min(chamfer, width * 0.16, max(0.02, (top - bottom) * 0.24))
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


def lofted_armor(builder, name, stations, material, bevel=0.016):
    rings = tuple(
        (z, armor_ring(width, bottom, top, chamfer))
        for z, width, bottom, top, chamfer in stations
    )
    return loft_rings(builder, name, rings, material, bevel=bevel)


def hull_band(builder, name, side, z0, z1, y0, y1, material,
              outward=0.035, thickness=0.42, bevel=0.010, samples=10):
    stations = []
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


def attached_side_block(builder, name, side, z, y, width, length, height,
                        material, outward=0.180, top_scale=0.82,
                        chamfer=0.080, bevel=0.012):
    center_x = side * (hull_half_width(z, y) + outward)
    chamfer_block(
        builder, name, (center_x, y, z), width, length, height,
        material, chamfer=chamfer, top_scale=top_scale, bevel=bevel,
    )
    return center_x


def surface_light(builder, name, side, z, y, width, height, material,
                  lift=0.035):
    x = side * (hull_half_width(z, y) + lift)
    builder.box(
        name, (x, y, z), (0.048, height, width),
        material, bevel=0.0025,
    )


def deck_plate(builder, name, x, z, width, length, material,
               top=1.490, thickness=0.080, bevel=0.006):
    builder.box(
        name, (x, top, z), (width, thickness, length),
        material, bevel=bevel,
    )


def side_window_strip(builder, name, side, x, y, z0, z1, count,
                      step=3, height=0.070, length=0.160, gap=0.035):
    if count <= 1:
        positions = ((z0 + z1) * 0.5,)
    else:
        usable = (z1 - z0) - length
        positions = tuple(
            z0 + length * 0.5 + usable * index / (count - 1)
            for index in range(count)
        )
    for index, z in enumerate(positions):
        builder.box(
            "%s-%02d" % (name, index),
            (side * x, y, z), (0.048, height, length),
            "RingBlue" if index % step == 1 else "HotWindow",
            bevel=0.0025,
        )


def build_main_hull(builder):
    progress("V6: building deep faceted battleship hull")
    hull_rings = tuple(
        (station[0], hull_profile(station[1:]))
        for station in HULL_STATIONS
    )
    loft_rings(builder, "Hull_ContinuousDeepWedge", hull_rings, "HullDark", 0.024)

    # The keel shares the hull station spacing and penetrates the low hull,
    # preventing the underside from reading as a separate hanging pod.
    lower = []
    for z, *values in HULL_STATIONS:
        bottom_width, bottom_y = values[0], values[1]
        waterline_width, waterline_y = values[2], values[3]
        lower.append((z, (
            (-bottom_width * 0.60, bottom_y - 0.10),
            (bottom_width * 0.60, bottom_y - 0.10),
            (bottom_width * 0.98, bottom_y + 0.24),
            (waterline_width * 0.97, waterline_y - 0.04),
            (-waterline_width * 0.97, waterline_y - 0.04),
            (-bottom_width * 0.98, bottom_y + 0.24),
        )))
    loft_rings(builder, "Hull_ContinuousArmoredKeel", tuple(lower), "HullBlack", 0.018)

    for side in (-1.0, 1.0):
        tag = "L" if side < 0.0 else "R"

        # Three long overlapping belts establish the reference ship's deep
        # broadside. Their inner surfaces are buried well inside the hull.
        for index, (z0, z1, y0, y1, material, outward) in enumerate((
            (-10.82, 10.90, -1.68, -0.73, "HullBlack", 0.028),
            (-10.72, 11.12, -0.76, 0.46, "HullMid", 0.046),
            (-9.92, 9.82, 0.50, 1.13, "HullBlue", 0.040),
        )):
            hull_band(
                builder, "ContinuousBroadsideBelt-%s-%02d" % (tag, index),
                side, z0, z1, y0, y1, material,
                outward=outward, thickness=0.58, bevel=0.012, samples=14,
            )

        # Thick hull pods give the middle of the ship the layered mass missing
        # from V5, while remaining interpenetrated armor rather than add-ons.
        for index, (z0, z1, y0, y1, material, outward) in enumerate((
            (-9.85, -6.20, -1.02, 0.28, "HullMid", 0.085),
            (-4.72, -1.25, -1.02, 0.34, "HullDark", 0.095),
            (0.20, 3.86, -0.98, 0.31, "HullMid", 0.090),
            (4.78, 7.75, -0.84, 0.24, "HullDark", 0.078),
        )):
            hull_band(
                builder, "ArmoredBroadsidePod-%s-%02d" % (tag, index),
                side, z0, z1, y0, y1, material,
                outward=outward, thickness=0.82, bevel=0.018, samples=10,
            )
            mid_z = (z0 + z1) * 0.5
            attached_side_block(
                builder, "PodSpine-%s-%02d" % (tag, index), side,
                mid_z, -0.18, 0.48, (z1 - z0) * 0.72, 0.54,
                "HullBlue" if index % 2 else "HullMid",
                outward=0.205, top_scale=0.74, chamfer=0.085, bevel=0.014,
            )
            surface_light(
                builder, "PodLamp-%s-%02d" % (tag, index), side,
                mid_z - 0.30, 0.025, 0.30, 0.054, "RingGlow", lift=0.565,
            )
            surface_light(
                builder, "PodBlueLamp-%s-%02d" % (tag, index), side,
                mid_z + 0.32, 0.025, 0.18, 0.054, "RingBlue", lift=0.565,
            )

        # Structural ribs are tall enough to bridge all belts and visually
        # lock the broadside into one manufactured assembly.
        for index, z in enumerate((-9.28, -6.42, -3.36, -0.26, 2.94, 6.08, 8.92)):
            hull_band(
                builder, "BroadsideRib-%s-%02d" % (tag, index), side,
                z - 0.070, z + 0.070, -1.67, 1.10,
                "Trim", outward=0.102, thickness=0.46, bevel=0.003, samples=2,
            )
            hull_band(
                builder, "RibHighlight-%s-%02d" % (tag, index), side,
                z - 0.025, z + 0.025, -0.72, 0.47,
                "HullSilver", outward=0.146, thickness=0.18, bevel=0.002, samples=2,
            )

        # Recessed hangar-bay frames sit directly on the mid belt.
        for index, (z0, z1) in enumerate(((-7.55, -4.90), (0.55, 3.04))):
            hull_band(
                builder, "HangarRecess-%s-%02d" % (tag, index), side,
                z0, z1, -0.70, 0.35, "HullBlack",
                outward=0.155, thickness=0.16, bevel=0.004,
            )
            for edge in (z0 + 0.055, z1 - 0.055):
                hull_band(
                    builder, "HangarFrameZ-%s-%02d-%s" % (
                        tag, index, "A" if edge < (z0 + z1) * 0.5 else "B"),
                    side, edge - 0.047, edge + 0.047, -0.82, 0.48,
                    "HullSilver", outward=0.205, thickness=0.22,
                    bevel=0.004, samples=2,
                )
            for y in (-0.76, 0.41):
                hull_band(
                    builder, "HangarFrameY-%s-%02d-%s" % (
                        tag, index, "A" if y < 0.0 else "B"),
                    side, z0, z1, y - 0.045, y + 0.045,
                    "HullMid", outward=0.200, thickness=0.20,
                    bevel=0.004, samples=8,
                )
            for light_index, ratio in enumerate((0.28, 0.50, 0.72)):
                surface_light(
                    builder, "HangarApproach-%s-%02d-%02d" % (tag, index, light_index),
                    side, lerp(z0 + 0.20, z1 - 0.20, ratio), 0.13,
                    0.24, 0.050,
                    "RingBlue" if light_index == 1 else "WarmWindow",
                    lift=0.166,
                )

        # Side casemates carry small twin guns. The housings overlap the hull
        # by more than half their depth and aim forward.
        for index, z in enumerate((-8.12, -4.58, 1.72, 5.44)):
            housing_x = attached_side_block(
                builder, "SideCasemate-%s-%02d" % (tag, index), side,
                z, -0.08, 0.64, 1.02, 0.62,
                "HullMid" if index % 2 else "HullDark",
                outward=0.205, top_scale=0.72, chamfer=0.085, bevel=0.012,
            )
            for barrel_index, z_offset in enumerate((-0.13, 0.13)):
                builder.cylinder(
                    "CasemateBarrel-%s-%02d-%02d" % (tag, index, barrel_index),
                    (side * (abs(housing_x) + 0.29), -0.04, z + z_offset + 0.42),
                    0.044, 0.72, "HullSilver", segments=12,
                    rotation=(math.pi * 0.5, 0.0, 0.0), bevel=0.003,
                )

        # Navigation lamps and lower task strips are embedded into the belts.
        for index, z in enumerate((-9.62, -7.22, -4.82, -2.30, 0.18, 2.66, 4.96, 7.20, 9.25)):
            surface_light(
                builder, "BroadsideLamp-%s-%02d" % (tag, index), side,
                z, 0.50, 0.23, 0.062,
                "RingBlue" if index % 4 == 1 else "RingGlow",
                lift=0.050,
            )
            surface_light(
                builder, "LowerTaskLamp-%s-%02d" % (tag, index), side,
                z + 0.15, -1.06, 0.30, 0.045, "DeepBlue", lift=0.050,
            )

        # Segmented power conduit follows the hull taper instead of floating.
        conduit_points = tuple(
            (z, hull_half_width(z, 0.83) + 0.116)
            for z in (-9.55, -7.25, -4.70, -1.60, 1.72, 4.88, 7.58, 9.38)
        )
        for index in range(len(conduit_points) - 1):
            z0, width0 = conduit_points[index]
            z1, width1 = conduit_points[index + 1]
            builder.cylinder_between(
                "BroadsideConduit-%s-%02d" % (tag, index),
                (side * width0, 0.83, z0),
                (side * width1, 0.83, z1),
                0.032, "HullSilver", segments=8, bevel=0.002,
            )


def build_dorsal_deck(builder):
    progress("V6: building full-width stepped dorsal terrace")
    lofted_armor(builder, "Deck_MainArmoredTerrace", (
        (-10.78, 3.28, 1.055, 1.455, 0.135),
        (-9.10, 3.62, 1.085, 1.505, 0.145),
        (-5.15, 3.77, 1.090, 1.525, 0.150),
        (-0.85, 3.72, 1.080, 1.515, 0.145),
        (3.95, 3.49, 1.045, 1.480, 0.140),
        (7.45, 2.99, 0.970, 1.395, 0.125),
        (10.35, 2.12, 0.835, 1.225, 0.095),
        (12.45, 1.16, 0.650, 0.965, 0.070),
        (13.90, 0.43, 0.475, 0.660, 0.045),
    ), "HullMid", 0.020)

    lofted_armor(builder, "Deck_RaisedCentralSpine", (
        (-9.88, 2.18, 1.430, 1.725, 0.105),
        (-7.72, 2.46, 1.455, 1.795, 0.115),
        (-3.25, 2.38, 1.455, 1.785, 0.110),
        (1.85, 2.10, 1.430, 1.735, 0.105),
        (5.55, 1.65, 1.365, 1.625, 0.090),
        (8.65, 1.03, 1.245, 1.435, 0.065),
        (11.15, 0.43, 0.980, 1.120, 0.040),
    ), "HullDark", 0.016)

    # Stacked side terraces create a recognizable three-level top plan. Each
    # tier sits on the layer below and is inset toward midships.
    for side in (-1.0, 1.0):
        tag = "L" if side < 0.0 else "R"
        for index, (z, width, length, height, material) in enumerate((
            (-8.58, 1.16, 2.24, 0.20, "HullDark"),
            (-5.70, 1.08, 2.72, 0.18, "HullMid"),
            (-2.28, 1.10, 2.58, 0.20, "HullDark"),
            (1.05, 1.02, 2.62, 0.18, "HullMid"),
            (4.24, 0.90, 2.18, 0.16, "HullDark"),
            (7.18, 0.74, 1.92, 0.14, "HullMid"),
        )):
            chamfer_block(
                builder, "DeckTerrace-%s-%02d" % (tag, index),
                (side * (3.18 - index * 0.15), 1.485 + height * 0.5, z),
                width, length, height, material,
                chamfer=0.075, top_scale=0.88, bevel=0.012,
            )
            deck_plate(
                builder, "TerraceInset-%s-%02d" % (tag, index),
                side * (3.18 - index * 0.15),
                z, width * 0.58, length * 0.66,
                "HullBlack", top=1.486 + height,
                thickness=0.035, bevel=0.004,
            )

        # Deck-edge rails overlap the main terrace.
        for index, (z0, z1) in enumerate((
            (-9.96, -6.42), (-6.24, -2.60), (-2.38, 1.18),
            (1.40, 4.72), (4.94, 7.86), (8.04, 10.22),
        )):
            hull_band(
                builder, "DeckEdgeRail-%s-%02d" % (tag, index), side,
                z0, z1, 1.16, 1.31, "HullSilver",
                outward=0.070, thickness=0.18, bevel=0.004, samples=8,
            )

        # Paired armor modules fill the long terrace without floating above it.
        for index, (z, x, width, length, material) in enumerate((
            (-9.30, 2.56, 0.70, 0.92, "HullDark"),
            (-7.38, 2.76, 0.62, 1.06, "HullMid"),
            (-4.08, 2.82, 0.72, 1.20, "HullDark"),
            (-1.08, 2.74, 0.64, 0.90, "HullMid"),
            (2.48, 2.62, 0.68, 1.05, "HullDark"),
            (5.42, 2.24, 0.60, 0.92, "HullMid"),
            (8.04, 1.65, 0.48, 0.76, "HullDark"),
        )):
            chamfer_block(
                builder, "DeckServiceModule-%s-%02d" % (tag, index),
                (side * x, 1.548, z), width, length, 0.155,
                material, chamfer=0.050, top_scale=0.82, bevel=0.008,
            )
            builder.box(
                "DeckServiceVent-%s-%02d" % (tag, index),
                (side * x, 1.638, z),
                (width * 0.50, 0.038, length * 0.47),
                "Trim", bevel=0.003,
            )

    # Transverse armor breaks and center spine details add scale across the
    # whole top silhouette.
    for index, z in enumerate((-9.82, -7.02, -4.12, -1.18, 1.86, 4.88, 7.74, 9.92)):
        width = 6.12 if z < 4.0 else 4.94 if z < 8.6 else 3.22
        builder.box(
            "DeckCrossSeam-%02d" % index, (0.0, 1.432, z),
            (width, 0.050, 0.055), "Trim", bevel=0.002,
        )

    builder.box(
        "CentralServiceTrench", (0.0, 1.754, -0.25),
        (0.30, 0.045, 13.80), "HullBlack", bevel=0.004,
    )
    for side in (-1.0, 1.0):
        builder.box(
            "CentralWalkway-%s" % ("L" if side < 0.0 else "R"),
            (side * 0.42, 1.770, -0.30),
            (0.095, 0.055, 13.20), "HullSilver", bevel=0.004,
        )

    # Forward deck shelves form the characteristic narrowing forecastle.
    for side in (-1.0, 1.0):
        tag = "L" if side < 0.0 else "R"
        for index, (z, x, width, length, top) in enumerate((
            (9.22, 1.40, 1.08, 1.55, 1.230),
            (10.60, 0.86, 0.82, 1.34, 1.075),
            (11.80, 0.44, 0.54, 1.08, 0.905),
        )):
            chamfer_block(
                builder, "ForecastleShelf-%s-%02d" % (tag, index),
                (side * x, top - 0.070, z),
                width, length, 0.140, "HullDark" if index % 2 else "HullMid",
                chamfer=0.045, top_scale=0.80, bevel=0.007,
            )


def command_stack(builder, name, z, base_y, base_width, base_depth,
                  levels, glazing_z, glazing_half_width):
    y = base_y
    for index, (half_width, depth, height, material) in enumerate(levels):
        lofted_armor(
            builder, "%s-Tier%d" % (name, index + 1),
            (
                (z - depth * 0.52, half_width * 0.84, y - 0.045, y + height + 0.025, min(0.10, half_width * 0.10)),
                (z - depth * 0.42, half_width * 0.94, y - 0.040, y + height + 0.030, min(0.12, half_width * 0.10)),
                (z + depth * 0.42, half_width * 0.94, y - 0.040, y + height + 0.030, min(0.12, half_width * 0.10)),
                (z + depth * 0.52, half_width * 0.82, y - 0.045, y + height + 0.015, min(0.10, half_width * 0.10)),
            ),
            material,
            0.016,
        )
        y += height

    top_height = levels[-1][2]
    for side in (-1.0, 1.0):
        side_window_strip(
            builder, "%s-SideGlazing-%s" % (
                name, "L" if side < 0.0 else "R"),
            side, glazing_half_width, y - top_height * 0.46,
            glazing_z[0], glazing_z[1], 7, step=3,
        )
    builder.box(
        "%s-FrontGlazing" % name,
        (0.0, y - top_height * 0.46, z + levels[-1][1] * 0.50),
        (glazing_half_width * 1.58, 0.075, 0.042),
        "HotWindow", bevel=0.003,
    )
    return y


def build_superstructures(builder):
    progress("V6: building stepped command citadel and control islands")

    # Aft citadel: the dominant silhouette, with a wide armored base and
    # overhanging bridge wings rooted directly into the command base.
    lofted_armor(builder, "AftCitadel_ArmoredBase", (
        (-9.15, 2.18, 1.405, 1.850, 0.115),
        (-8.48, 2.82, 1.430, 2.015, 0.145),
        (-4.15, 2.72, 1.430, 2.010, 0.140),
        (-3.54, 2.08, 1.405, 1.825, 0.110),
    ), "HullMid", 0.021)
    lofted_armor(builder, "AftCitadel_TowerDeck", (
        (-8.52, 2.04, 1.970, 2.275, 0.100),
        (-7.92, 2.34, 2.000, 2.390, 0.120),
        (-4.78, 2.20, 2.000, 2.355, 0.110),
        (-4.18, 1.55, 1.970, 2.190, 0.085),
    ), "HullDark", 0.018)
    lofted_armor(builder, "AftCitadel_BridgeBlock", (
        (-7.78, 1.42, 2.350, 2.625, 0.075),
        (-7.30, 1.64, 2.375, 2.735, 0.090),
        (-5.35, 1.58, 2.375, 2.700, 0.085),
        (-4.92, 1.12, 2.340, 2.540, 0.060),
    ), "HullLight", 0.015)
    lofted_armor(builder, "AftCitadel_BridgeCap", (
        (-7.30, 1.08, 2.690, 2.850, 0.060),
        (-6.98, 1.30, 2.710, 2.920, 0.070),
        (-5.70, 1.25, 2.710, 2.900, 0.065),
        (-5.40, 0.88, 2.680, 2.810, 0.050),
    ), "HullDark", 0.012)

    for side in (-1.0, 1.0):
        tag = "L" if side < 0.0 else "R"
        chamfer_block(
            builder, "AftBridgeWing-%s" % tag,
            (side * 2.80, 1.895, -6.20),
            1.40, 3.18, 0.300, "HullMid",
            chamfer=0.110, top_scale=0.82, bevel=0.014,
        )
        builder.box(
            "AftBridgeWingCap-%s" % tag,
            (side * 2.80, 2.060, -6.20),
            (1.02, 0.055, 2.46), "HullDark", bevel=0.005,
        )
        side_window_strip(
            builder, "AftBridgeWindow-%s" % tag, side,
            1.555, 2.520, -6.88, -5.74, 8, step=3,
            height=0.078, length=0.150,
        )
        side_window_strip(
            builder, "AftTowerWindow-%s" % tag, side,
            2.255, 2.110, -7.52, -4.92, 9, step=4,
            height=0.070, length=0.155,
        )
        for index, z in enumerate((-7.74, -6.62, -5.16, -4.46)):
            builder.box(
                "AftCitadelLamp-%s-%02d" % (tag, index),
                (side * 2.365, 2.180, z),
                (0.050, 0.067, 0.170),
                "RingBlue" if index % 2 else "HotWindow",
                bevel=0.0025,
            )

    builder.box(
        "AftCitadel_FrontGlazing", (0.0, 2.545, -4.845),
        (1.78, 0.100, 0.040), "HotWindow", bevel=0.003,
    )
    builder.cylinder(
        "AftCitadel_MastBase", (0.0, 3.000, -6.24),
        0.155, 0.36, "HullDark", segments=16, bevel=0.010,
    )
    builder.cylinder(
        "AftCitadel_Mast", (0.0, 3.355, -6.24),
        0.060, 0.72, "HullSilver", segments=12, bevel=0.004,
    )
    builder.box(
        "AftCitadel_MastYard", (0.0, 3.620, -6.24),
        (1.10, 0.060, 0.130), "HullMid", bevel=0.005,
    )
    builder.box(
        "AftCitadel_Beacon", (0.0, 3.700, -6.24),
        (0.16, 0.050, 0.070), "TopLight", bevel=0.003,
    )

    # Relatively low midship command block keeps the aft citadel dominant.
    command_stack(
        builder, "MidFireControl", -0.20, 1.500,
        2.00, 3.00,
        (
            (1.78, 2.80, 0.360, "HullDark"),
            (1.32, 2.12, 0.360, "HullMid"),
            (0.88, 1.42, 0.300, "HullLight"),
        ),
        (-1.34, 0.96), 0.92,
    )
    for side in (-1.0, 1.0):
        tag = "L" if side < 0.0 else "R"
        chamfer_block(
            builder, "MidControlShoulder-%s" % tag,
            (side * 2.06, 1.665, 0.28),
            0.78, 2.04, 0.18, "HullMid",
            chamfer=0.060, top_scale=0.82, bevel=0.008,
        )
        builder.box(
            "MidControlVent-%s" % tag,
            (side * 2.42, 1.690, 0.28),
            (0.050, 0.130, 0.74), "Trim", bevel=0.004,
        )

    # Forward gunnery director is lower again, creating the reference's
    # descending bridge rhythm toward the bow.
    command_stack(
        builder, "ForwardFireControl", 5.08, 1.405,
        1.14, 1.92,
        (
            (1.04, 1.82, 0.250, "HullMid"),
            (0.70, 1.24, 0.260, "HullDark"),
        ),
        (4.42, 5.74), 0.59,
    )
    builder.cylinder(
        "ForwardFireControl_SensorPost", (0.0, 1.965, 5.08),
        0.075, 0.44, "HullSilver", segments=12, bevel=0.004,
    )
    builder.box(
        "ForwardFireControl_SensorBar", (0.0, 2.190, 5.08),
        (0.74, 0.070, 0.130), "RingGlow", bevel=0.004,
    )

    # Reinforced command causeway visually and geometrically joins all three
    # islands to the central deck spine.
    builder.box(
        "CommandCauseway", (0.0, 1.720, -0.72),
        (0.64, 0.180, 10.36), "HullDark", bevel=0.012,
    )
    for side in (-1.0, 1.0):
        builder.box(
            "CausewayRail-%s" % ("L" if side < 0.0 else "R"),
            (side * 0.43, 1.825, -0.72),
            (0.075, 0.060, 9.86), "HullSilver", bevel=0.004,
        )


def heavy_turret(builder, name, x, z, scale, base_y, facing=1.0):
    builder.cylinder(
        "%s-Barbette" % name, (x, base_y + 0.070, z),
        0.70 * scale, 0.18, "HullDark", segments=24, bevel=0.010,
    )
    chamfer_block(
        builder, "%s-Housing" % name, (x, base_y + 0.285, z),
        1.42 * scale, 1.54 * scale, 0.32 * scale,
        "HullMid", chamfer=0.160 * scale, top_scale=0.72, bevel=0.013,
    )
    chamfer_block(
        builder, "%s-Mantlet" % name,
        (x, base_y + 0.340, z + facing * 0.52 * scale),
        1.04 * scale, 0.78 * scale, 0.235 * scale,
        "HullLight", chamfer=0.105 * scale, top_scale=0.74, bevel=0.009,
    )
    chamfer_block(
        builder, "%s-Roof" % name, (x, base_y + 0.475, z),
        0.96 * scale, 1.04 * scale, 0.085,
        "HullDark", chamfer=0.085 * scale, top_scale=0.76, bevel=0.005,
    )
    for offset in (-0.215, 0.215):
        tag = "A" if offset < 0.0 else "B"
        builder.box(
            "%s-Barrel-%s" % (name, tag),
            (x + offset * scale, base_y + 0.345, z + facing * 1.48 * scale),
            (0.070 * scale, 0.070 * scale, 1.92 * scale),
            "HullSilver", bevel=0.0035,
        )
        builder.box(
            "%s-Sleeve-%s" % (name, tag),
            (x + offset * scale, base_y + 0.345, z + facing * 0.82 * scale),
            (0.150 * scale, 0.150 * scale, 0.52 * scale),
            "HullDark", bevel=0.005,
        )
        builder.box(
            "%s-Muzzle-%s" % (name, tag),
            (x + offset * scale, base_y + 0.345, z + facing * 2.39 * scale),
            (0.112 * scale, 0.112 * scale, 0.24 * scale),
            "Trim", bevel=0.003,
        )


def build_armament(builder):
    progress("V6: building integrated batteries and point defense")
    heavy_turret(builder, "Turret_ForwardL", -1.44, 7.52, 0.82, 1.485)
    heavy_turret(builder, "Turret_ForwardR", 1.44, 7.52, 0.82, 1.485)
    heavy_turret(builder, "Turret_MidL", -1.62, 3.40, 0.88, 1.470)
    heavy_turret(builder, "Turret_MidR", 1.62, 3.40, 0.88, 1.470)
    heavy_turret(builder, "Turret_Main", 0.0, -2.86, 1.00, 1.705)
    heavy_turret(builder, "Turret_Aft", 0.0, -9.25, 0.92, 1.480, facing=-1.0)

    for index, (side, z) in enumerate((
        (-1.0, -7.10), (1.0, -7.10),
        (-1.0, -0.62), (1.0, -0.62),
        (-1.0, 4.48), (1.0, 4.48),
        (-1.0, 8.34), (1.0, 8.34),
    )):
        x = side * (2.74 if abs(z) < 7.8 else 1.92)
        chamfer_block(
            builder, "CIWS-%02d" % index, (x, 1.635, z),
            0.50, 0.58, 0.190, "HullDark",
            chamfer=0.080, top_scale=0.72, bevel=0.007,
        )
        builder.cylinder(
            "CIWS_Barrel-%02d" % index, (x, 1.725, z + 0.34),
            0.035, 0.46, "HullSilver", segments=10,
            rotation=(math.pi * 0.5, 0.0, 0.0), bevel=0.002,
        )

    for side in (-1.0, 1.0):
        tag = "L" if side < 0.0 else "R"
        for index, z in enumerate((-8.34, -4.86, -1.38, 2.10, 5.42, 8.72)):
            x = side * (3.16 - max(0.0, z - 5.5) * 0.22)
            builder.box(
                "DeckTaskLamp-%s-%02d" % (tag, index),
                (x, 1.640, z), (0.13, 0.040, 0.19),
                "RingBlue" if index % 3 == 1 else "RingGlow",
                bevel=0.002,
            )

    # Recessed deck vents and armored cable runs.
    for side in (-1.0, 1.0):
        tag = "L" if side < 0.0 else "R"
        for index, z in enumerate((-8.72, -6.52, -3.72, 0.18, 3.92, 6.82)):
            builder.box(
                "DeckVent-%s-%02d" % (tag, index),
                (side * 2.26, 1.622, z),
                (0.36, 0.045, 0.72), "HullBlack", bevel=0.004,
            )
            for offset in (-0.34, 0.34):
                builder.box(
                    "DeckVentCap-%s-%02d-%s" % (
                        tag, index, "A" if offset < 0.0 else "B"),
                    (side * 2.26, 1.648, z + offset),
                    (0.42, 0.065, 0.075), "HullSilver", bevel=0.003,
                )


def build_bow_and_keel(builder):
    progress("V6: building layered prow and ventral systems")
    for side in (-1.0, 1.0):
        tag = "L" if side < 0.0 else "R"
        for index, (z0, z1, y0, y1, material, outward) in enumerate((
            (6.32, 10.12, -0.68, 0.20, "HullDark", 0.055),
            (7.10, 11.48, 0.16, 0.83, "HullMid", 0.065),
            (8.22, 12.72, -0.48, 0.16, "HullDark", 0.052),
            (9.34, 13.42, 0.46, 0.73, "HullLight", 0.044),
        )):
            hull_band(
                builder, "ProwArmor-%s-%02d" % (tag, index), side,
                z0, z1, y0, y1, material,
                outward=outward, thickness=0.32, bevel=0.012, samples=12,
            )
        for index, z in enumerate((8.22, 9.64, 10.94, 12.12)):
            surface_light(
                builder, "ProwLamp-%s-%02d" % (tag, index), side,
                z, 0.22, 0.20, 0.052,
                "RingBlue" if index % 2 else "RingGlow",
                lift=0.058,
            )

    # Central prow rails and layered ram are directly embedded in the forecastle.
    builder.box(
        "ProwRailRecess", (0.0, 0.785, 10.52),
        (0.46, 0.070, 5.86), "Trim", bevel=0.004,
    )
    for side in (-1.0, 1.0):
        builder.box(
            "ProwRail-%s" % ("L" if side < 0.0 else "R"),
            (side * 0.20, 0.825, 10.42),
            (0.095, 0.095, 5.54), "HullSilver", bevel=0.005,
        )
    lofted_armor(builder, "LayeredProwRam", (
        (9.36, 0.66, 0.700, 0.970, 0.040),
        (10.66, 0.52, 0.645, 0.875, 0.035),
        (12.40, 0.30, 0.505, 0.690, 0.025),
        (13.86, 0.10, 0.420, 0.500, 0.012),
    ), "HullMid", 0.010)

    lofted_armor(builder, "VentralSensorHousing", (
        (-3.20, 1.44, -1.985, -1.620, 0.070),
        (-1.10, 1.70, -2.020, -1.570, 0.080),
        (1.72, 1.52, -1.925, -1.520, 0.070),
        (4.10, 0.94, -1.630, -1.290, 0.050),
    ), "HullDark", 0.012)
    for index in range(7):
        builder.box(
            "VentralLens-%02d" % index,
            (0.0, -1.995 + index * 0.010, -2.72 + index * 0.87),
            (0.82 if index < 5 else 0.60, 0.035, 0.28),
            "RingBlue" if index % 2 == 0 else "RingGlow",
            bevel=0.003,
        )


def build_stern(builder):
    progress("V6: building connected four-engine stern bank")
    lofted_armor(builder, "SternEngineArmor", (
        (-9.92, 3.54, -1.860, 1.205, 0.145),
        (-10.62, 3.42, -2.060, 1.080, 0.135),
        (-11.18, 3.08, -2.240, 0.720, 0.115),
    ), "HullDark", 0.021)
    lofted_armor(builder, "SternEngineHousing", (
        (-10.32, 2.95, -2.020, 1.060, 0.120),
        (-10.88, 2.88, -2.165, 0.935, 0.110),
        (-11.34, 2.62, -2.280, 0.600, 0.095),
    ), "HullMid", 0.018)

    for index, y in enumerate((-2.14, -1.16)):
        builder.box(
            "SternCrossBand-%02d" % index,
            (0.0, y + 0.38, -10.74),
            (5.44, 0.20, 0.90),
            "HullBlack" if index == 0 else "HullBlue",
            bevel=0.010,
        )

    # Engine positions are mirrored by the Java flame renderer.
    for tag, x in (("L", -2.70), ("R", 2.70)):
        for row, y in enumerate((-2.14, -1.16)):
            builder.box(
                "EngineHousing-%s-%d" % (tag, row),
                (x, y, -11.12), (1.48, 0.82, 1.20),
                "HullMid", bevel=0.045,
            )
            builder.cylinder(
                "EngineBell-%s-%d" % (tag, row),
                (x, y, -11.15), 0.64, 0.92, "HullDark",
                segments=32, bevel=0.014, radius_top=0.49,
            )
            builder.cylinder(
                "EngineInner-%s-%d" % (tag, row),
                (x, y, -11.525), 0.50, 0.13, "HullBlack",
                segments=32, bevel=0.004,
            )
            builder.torus_z(
                "EngineGlowRing-%s-%d" % (tag, row),
                (x, y, -11.595), 0.415, 0.034,
                "EngineCyan", major_segments=40, minor_segments=6,
            )
            builder.cylinder(
                "EngineCore-%s-%d" % (tag, row),
                (x, y, -11.582), 0.262, 0.065, "EngineCore",
                segments=32, bevel=0.0,
            )

    for index in range(13):
        x = -2.46 + index * 0.41
        builder.box(
            "SternRadiator-%02d" % index, (x, 0.66, -11.36),
            (0.14, 0.48, 0.74), "HullBlue" if index % 3 else "HullSilver",
            bevel=0.004,
        )

    for side in (-1.0, 1.0):
        tag = "L" if side < 0.0 else "R"
        builder.box(
            "SternNavStrip-%s" % tag,
            (side * 2.62, 0.88, -11.49),
            (0.16, 0.055, 0.62), "RingBlue", bevel=0.004,
        )


def create_preview(scene):
    preview = bpy.data.collections.new("PREVIEW")
    scene.collection.children.link(preview)

    camera_data = bpy.data.cameras.new("PreviewCamera")
    camera = bpy.data.objects.new("PreviewCamera", camera_data)
    preview.objects.link(camera)
    camera.location = (-45.0, 24.0, 31.0)
    target = Vector((0.0, 0.10, 0.65))
    forward = (target - camera.location).normalized()
    right = forward.cross(Vector((0.0, 1.0, 0.0))).normalized()
    true_up = right.cross(forward).normalized()
    camera.matrix_world = Matrix.Translation(camera.location) @ Matrix((
        right, true_up, -forward,
    )).transposed().to_4x4()
    camera_data.lens = 56.0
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

    area_light("Key", 11200.0, 19.0, (0.84, 0.91, 1.0), (-25.0, 28.0, 20.0))
    area_light("Fill", 7600.0, 23.0, (0.72, 0.84, 1.0), (25.0, 8.0, 12.0))
    area_light("Rim", 6400.0, 16.0, (0.40, 0.63, 1.0), (11.0, 13.0, -31.0))
    area_light("KeelFill", 4300.0, 21.0, (0.48, 0.64, 0.88), (3.0, -22.0, 9.0))

    world = scene.world or bpy.data.worlds.new("World")
    scene.world = world
    world.use_nodes = True
    background = next(
        (node for node in world.node_tree.nodes
         if node.bl_idname == "ShaderNodeBackground"),
        None,
    )
    if background is not None:
        background.inputs["Color"].default_value = (0.0016, 0.0029, 0.0065, 1.0)
        background.inputs["Strength"].default_value = 0.32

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
    scene.view_settings.exposure = 0.68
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

    progress("V6: joining %d model objects" % len(builder.objects))
    ship = builder.join("SM_Dreadnought_Reforged")
    ship.show_name = False
    ship["variant_id"] = "reforged"
    ship["revision"] = "v6-layered-capital-citadel"
    ship["source_reference"] = "res/星舰1.jpg"
    triangle_count = sum(len(poly.vertices) - 2 for poly in ship.data.polygons)
    dimensions = tuple(round(value, 3) for value in ship.dimensions)
    progress(
        "V6 complete: %d vertices, %d triangles, dimensions %s"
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
