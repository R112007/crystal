"""Build starship 1 as a broad, armored line battleship.

Run with:
    blender --background --python-exit-code 1 --python blender/build_dreadnought_v3.py

Axes: +X starboard, +Y dorsal, +Z bow.

V3 is a deliberate silhouette rebuild rather than a material pass over V2.
The long blade-like hull is replaced by a shorter, broader armored citadel with
thick integrated side caissons, a deep keel, three connected command masses and
forward superfiring batteries. All lamps, turrets and conduits intersect hull
or deck structure. Old model files are never opened or overwritten here.
"""

import importlib.util
import math
import sys
from pathlib import Path

import bpy
from mathutils import Matrix, Vector


ROOT = Path(__file__).resolve().parents[1]
BLEND_PATH = ROOT / "blender" / "dreadnought.blend"
PREVIEW_PATH = ROOT / "build" / "dreadnought-v3-preview.png"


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
lerp = v2.lerp


# z, bottom width/Y, waterline width/Y, maximum width/Y, shoulder width/Y,
# deck width/Y. The ship is intentionally shorter and much fuller than V2.
HULL_STATIONS = (
    (-11.55, 2.75, -2.30, 3.48, -1.55, 4.22, -0.18, 3.92, 1.08, 3.25, 1.58),
    (-10.35, 3.05, -2.54, 3.88, -1.67, 4.62, -0.16, 4.30, 1.12, 3.56, 1.64),
    (-8.20, 3.18, -2.68, 4.15, -1.74, 4.93, -0.10, 4.56, 1.16, 3.82, 1.69),
    (-5.20, 3.22, -2.72, 4.24, -1.70, 5.02, -0.02, 4.66, 1.19, 3.90, 1.70),
    (-1.70, 3.16, -2.62, 4.16, -1.58, 4.92, 0.06, 4.56, 1.17, 3.79, 1.66),
    (2.30, 3.02, -2.46, 3.96, -1.44, 4.66, 0.14, 4.28, 1.12, 3.54, 1.59),
    (5.20, 2.72, -2.19, 3.55, -1.25, 4.15, 0.23, 3.78, 1.03, 3.08, 1.47),
    (7.35, 2.24, -1.80, 2.92, -0.98, 3.42, 0.31, 3.04, 0.91, 2.43, 1.27),
    (8.95, 1.60, -1.32, 2.08, -0.67, 2.42, 0.38, 2.10, 0.78, 1.64, 1.01),
    (10.25, 0.92, -0.80, 1.22, -0.35, 1.44, 0.44, 1.20, 0.62, 0.91, 0.75),
    (11.25, 0.34, -0.30, 0.48, -0.12, 0.58, 0.47, 0.46, 0.52, 0.33, 0.52),
    (11.92, 0.045, -0.06, 0.075, -0.02, 0.10, 0.48, 0.075, 0.49, 0.045, 0.48),
)

# Keep V2 helper functions in sync with the new hull table.
v2.HULL_STATIONS = HULL_STATIONS


def interpolate_station(z):
    return v2.interpolate_station(z)


def make_materials():
    return {
        "HullBlack": create_material("HullBlack", "070b10", 0.52, 0.52),
        "HullDark": create_material("HullDark", "202a34", 0.64, 0.42),
        "HullMid": create_material("HullMid", "53616d", 0.68, 0.38),
        "HullLight": create_material("HullLight", "a6afb7", 0.62, 0.32),
        "HullBlue": create_material("HullBlue", "2d4054", 0.56, 0.40),
        "DeepBlue": create_material("DeepBlue", "132438", 0.54, 0.42),
        "Trim": create_material("Trim", "0a0e13", 0.76, 0.34),
        "Gold": create_material("Gold", "d5dce2", 0.76, 0.27),
        "Silver": create_material("Silver", "bec7cf", 0.72, 0.29),
        "Ceramic": create_material("Ceramic", "d7e0e6", 0.24, 0.29),
        "CargoOrange": create_material("CargoOrange", "f7fbff", 0.08, 0.24, 0.35),
        "WarmWindow": create_material("WarmWindow", "edf5ff", 0.06, 0.22, 0.48),
        "HotWindow": create_material("HotWindow", "ffffff", 0.05, 0.20, 0.55),
        "TopLight": create_material("TopLight", "8493a3", 0.25, 0.32),
        "RingGlow": create_material("RingGlow", "edf8ff", 0.08, 0.22, 0.92),
        "RingBlue": create_material("RingBlue", "43b9ff", 0.08, 0.20, 1.12),
        "EngineCyan": create_material("EngineCyan", "62c9ff", 0.08, 0.20, 2.15),
        "EngineCore": create_material("EngineCore", "efffff", 0.03, 0.15, 2.65),
        "PlasmaBlue": create_material("PlasmaBlue", "79d8ff", 0.05, 0.18, 2.25),
    }


def armor_ring(width, bottom, top, chamfer=0.10):
    """Eight-sided cross-section used for the armored deck and citadel."""
    chamfer = min(chamfer, width * 0.18, max(0.02, (top - bottom) * 0.22))
    return (
        (-width * 0.82, bottom),
        (width * 0.82, bottom),
        (width, bottom + chamfer),
        (width, top - chamfer),
        (width * 0.78, top),
        (0.0, top + 0.045),
        (-width * 0.78, top),
        (-width, top - chamfer),
        (-width, bottom + chamfer),
    )


def lofted_armor(builder, name, stations, material, bevel=0.018):
    rings = tuple(
        (z, armor_ring(width, bottom, top))
        for z, width, bottom, top in stations
    )
    return v2.loft_rings(builder, name, rings, material, bevel=bevel)


def side_shell(builder, name, side, z0, z1, y0, y1, material,
               level, outward, thickness, bevel=0.010):
    return v2.side_panel(
        builder, name, side, z0, z1, y0, y1, material,
        width_level=level, outward=outward, thickness=thickness, bevel=bevel,
    )


def side_caisson(builder, name, side, sections, material, bevel=0.020):
    """Loft a thick side armor caisson whose ends taper into the main hull."""
    rings = []
    for z, y0, y1, outward, penetration in sections:
        hull_width = interpolate_station(z)[4]
        inner = side * (hull_width - penetration)
        outer = side * (hull_width + outward)
        shoulder = side * (hull_width + outward - 0.055)
        chamfer = min(0.12, (y1 - y0) * 0.15)
        rings.append((z, (
            (inner, y0 + 0.08),
            (shoulder, y0 + 0.015),
            (outer, y0 + chamfer),
            (outer, y1 - chamfer),
            (shoulder, y1 - 0.015),
            (inner, y1 - 0.08),
        )))
    return v2.loft_rings(builder, name, tuple(rings), material, bevel=bevel)


def build_main_hull(builder):
    progress("V3: building broad armored hull and deep keel")
    rings = tuple((station[0], v2.hull_profile(station[1:])) for station in HULL_STATIONS)
    v2.loft_rings(builder, "Hull_MainArmoredBody", rings, "HullDark", 0.028)

    lower = []
    for z, *values in HULL_STATIONS:
        bottom_width, bottom_y = values[0], values[1]
        waterline_width, waterline_y = values[2], values[3]
        lower.append((z, (
            (-bottom_width * 0.66, bottom_y - 0.16),
            (bottom_width * 0.66, bottom_y - 0.16),
            (bottom_width * 1.04, bottom_y + 0.28),
            (waterline_width * 0.97, waterline_y),
            (-waterline_width * 0.97, waterline_y),
            (-bottom_width * 1.04, bottom_y + 0.28),
        )))
    v2.loft_rings(builder, "Hull_DeepArmoredKeel", tuple(lower), "HullBlack", 0.020)

    for side in (-1.0, 1.0):
        tag = "L" if side < 0.0 else "R"

        # One continuous caisson gives the broadside real volume. Its tapered
        # ends disappear into the hull instead of reading as attached boxes.
        side_caisson(builder, "ArmoredCaisson-%s" % tag, side, (
            (-10.42, -1.50, 0.02, 0.16, 0.58),
            (-9.20, -1.69, 0.14, 0.27, 0.76),
            (-6.35, -1.80, 0.22, 0.32, 0.86),
            (-2.20, -1.74, 0.23, 0.33, 0.88),
            (1.85, -1.62, 0.22, 0.31, 0.82),
            (4.65, -1.38, 0.17, 0.25, 0.70),
            (6.72, -1.12, 0.04, 0.12, 0.48),
        ), "HullMid", 0.024)

        # Overlapping armor tiles add a layered surface without exposing the
        # rectangular construction blocks that made V2 read as assembled cubes.
        for index, (z0, z1, material) in enumerate((
            (-9.35, -6.35, "HullBlue"),
            (-6.15, -2.15, "HullDark"),
            (-1.95, 2.25, "HullBlue"),
            (2.48, 5.25, "HullDark"),
        )):
            side_shell(
                builder, "CaissonArmorTile-%s-%02d" % (tag, index), side,
                z0, z1, -1.43, 0.02, material, 4,
                outward=0.355 + index * 0.004, thickness=0.18,
                bevel=0.024,
            )

        # Upper shoulder plates break up the broad top silhouette and visibly
        # return the upper hull into the deck.
        for index, (z0, z1, material) in enumerate((
            (-10.15, -5.10, "HullDark"),
            (-4.92, 1.72, "HullMid"),
            (1.94, 6.55, "HullDark"),
        )):
            side_shell(
                builder, "UpperShoulder-%s-%02d" % (tag, index), side,
                z0, z1, 0.32, 1.18, material, 6,
                outward=0.14, thickness=0.48, bevel=0.025,
            )

        # Dark longitudinal trenches and bright mechanical rails give the side
        # enough contrast to read at gameplay distance.
        for index, (y, height, material) in enumerate((
            (-1.36, 0.095, "Trim"),
            (-0.88, 0.070, "Gold"),
            (-0.28, 0.085, "HullBlack"),
            (0.62, 0.075, "Silver"),
            (1.03, 0.060, "Trim"),
        )):
            level = 4 if y < 0.20 else 6
            side_shell(
                builder, "FlankRail-%s-%02d" % (tag, index), side,
                -10.12, 6.72, y - height, y + height, material, level,
                outward=0.39 if level == 4 else 0.20, thickness=0.28,
                bevel=0.006,
            )

        # Three real armored broadside casemates, each sunk into the caisson.
        for index, (z, length) in enumerate(((-7.70, 1.65), (-1.65, 1.85), (4.10, 1.55))):
            outer = interpolate_station(z)[4] + 0.40
            v2.chamfer_block(
                builder, "BroadsideCasemate-%s-%02d" % (tag, index),
                (side * outer, 0.18, z), 0.42, length, 0.76,
                "HullMid", chamfer=0.10, top_scale=0.86, bevel=0.024,
            )
            for barrel in (-0.18, 0.18):
                builder.cylinder(
                    "BroadsideGun-%s-%02d-%s" % (
                        tag, index, "A" if barrel < 0.0 else "B"),
                    (side * (outer + 0.31), 0.18 + barrel, z + 0.46),
                    0.055, 0.84, "Silver", segments=12,
                    rotation=(math.pi * 0.5, 0.0, 0.0), bevel=0.004,
                )

        # Flush rectangular lights, not detached beads.
        for index, z in enumerate((-9.25, -7.05, -4.65, -2.10, 0.65, 2.95, 5.25)):
            x = side * (interpolate_station(z)[2] + 0.785)
            builder.box(
                "CaissonLight-%s-%02d" % (tag, index),
                (x, 0.72, z), (0.045, 0.095, 0.33),
                "RingGlow" if index % 3 else "RingBlue", bevel=0.004,
            )
            if index < 5:
                builder.box(
                    "HangarGlow-%s-%02d" % (tag, index),
                    (x - side * 0.008, -0.63, z + 0.22),
                    (0.050, 0.085, 0.45), "DeepBlue", bevel=0.004,
                )

        # Ribs clamp the caisson into the main hull.
        for index, z in enumerate((-9.35, -6.15, -2.80, 0.75, 4.05, 6.25)):
            side_shell(
                builder, "ArmorRib-%s-%02d" % (tag, index), side,
                z - 0.075, z + 0.075, -1.72, 1.13, "HullDark", 4,
                outward=0.43, thickness=0.58, bevel=0.012,
            )


def build_dorsal_deck(builder):
    progress("V3: building layered armored deck")
    deck = (
        (-10.30, 2.80, 1.34, 1.80),
        (-8.30, 3.28, 1.38, 1.91),
        (-5.20, 3.52, 1.38, 1.97),
        (-1.20, 3.45, 1.37, 1.96),
        (2.60, 3.12, 1.33, 1.88),
        (5.65, 2.48, 1.22, 1.72),
        (8.25, 1.55, 0.97, 1.39),
        (10.42, 0.56, 0.62, 0.86),
    )
    lofted_armor(builder, "Deck_MainArmoredTerrace", deck, "HullMid", 0.024)

    ridge = (
        (-9.55, 2.26, 1.82, 2.18),
        (-7.60, 2.68, 1.84, 2.30),
        (-3.60, 2.78, 1.84, 2.35),
        (0.85, 2.57, 1.82, 2.30),
        (4.40, 2.05, 1.73, 2.16),
        (7.25, 1.30, 1.48, 1.83),
        (9.65, 0.44, 0.91, 1.12),
    )
    lofted_armor(builder, "Deck_RaisedArmorSpine", ridge, "HullDark", 0.022)

    # Four broad terraces create a readable, but not overexposed, top hierarchy.
    for index, (z0, z1, width0, width1, material) in enumerate((
        (-9.7, -5.1, 2.36, 2.52, "HullMid"),
        (-4.9, -0.4, 2.50, 2.38, "HullDark"),
        (-0.2, 3.8, 2.30, 2.04, "HullMid"),
        (4.0, 7.6, 1.92, 1.25, "HullDark"),
    )):
        v2.tapered_spine(
            builder, "DorsalTerrace-%02d" % index, z0, z1,
            width0, width1, 2.02, 2.00,
            2.16 + index * 0.015, 2.12,
            material, bevel=0.018,
        )
        builder.box(
            "DorsalTerraceTrench-%02d" % index,
            (0.0, 2.18 + index * 0.015, (z0 + z1) * 0.5),
            (width1 * 1.14, 0.048, z1 - z0 - 0.28),
            "HullBlack", bevel=0.008,
        )

    # Continuous command causeway keeps the three islands visually connected.
    v2.tapered_spine(
        builder, "CommandCauseway", -9.0, 7.15, 0.80, 0.34,
        2.10, 1.66, 2.35, 1.88, "HullDark", bevel=0.014,
    )
    for side in (-1.0, 1.0):
        tag = "L" if side < 0.0 else "R"
        v2.longitudinal_box(
            builder, "CausewayRail-%s" % tag, side * 0.63, 2.35,
            -8.70, 6.82, 0.085, 0.045, 0.10, "Silver", bevel=0.004,
        )

        # Deck-edge running trim is broken into rectangular segments.
        for index, (z0, z1) in enumerate((
            (-9.15, -6.45), (-6.10, -2.55), (-2.20, 1.65), (2.00, 5.10),
        )):
            side_shell(
                builder, "DeckRail-%s-%02d" % (tag, index), side,
                z0, z1, 1.61, 1.76, "Silver", 6,
                outward=0.055, thickness=0.15, bevel=0.006,
            )

    # Low deck machinery sits on the terrace with a dark trench around it.
    for side in (-1.0, 1.0):
        tag = "L" if side < 0.0 else "R"
        for index, (z, width, length) in enumerate((
            (-8.55, 0.70, 1.18), (-6.75, 0.56, 0.76),
            (-3.55, 0.75, 1.32), (-1.55, 0.55, 0.72),
            (1.75, 0.63, 0.92), (3.55, 0.54, 0.78),
        )):
            x = side * (2.02 if abs(z) > 4.0 else 2.30)
            v2.chamfer_block(
                builder, "DeckMachinery-%s-%02d" % (tag, index),
                (x, 2.28, z), width, length, 0.22,
                "HullMid" if index % 2 == 0 else "HullBlue",
                chamfer=0.08, top_scale=0.86, bevel=0.012,
            )
            builder.box(
                "DeckMachineryCap-%s-%02d" % (tag, index),
                (x, 2.405, z), (width * 0.72, 0.045, length * 0.70),
                "HullBlack", bevel=0.005,
            )


def bridge_windows(builder, name, x, y, z0, z1, count, blue_every=3):
    length = z1 - z0
    for index in range(count):
        z = z0 + length * (index + 0.5) / count
        builder.box(
            "%s-%02d" % (name, index),
            (x, y, z), (0.045, 0.105, min(0.24, length / count * 0.48)),
            "RingBlue" if blue_every and index % blue_every == 1 else "HotWindow",
            bevel=0.004,
        )


def build_superstructures(builder):
    progress("V3: building three connected armored command masses")

    # Aft citadel: one continuous faceted mass rather than stacked cube tiers.
    lofted_armor(builder, "AftCitadel_Base", (
        (-9.95, 2.58, 1.98, 2.55),
        (-8.85, 3.05, 2.01, 2.78),
        (-6.30, 2.88, 2.02, 2.82),
        (-4.85, 2.18, 2.00, 2.47),
    ), "HullMid", 0.032)
    lofted_armor(builder, "AftCitadel_Tower", (
        (-8.90, 2.05, 2.72, 3.55),
        (-8.25, 2.28, 2.74, 3.72),
        (-6.25, 2.10, 2.74, 3.66),
        (-5.38, 1.58, 2.66, 3.25),
    ), "HullDark", 0.030)
    lofted_armor(builder, "AftCitadel_Bridge", (
        (-8.64, 1.36, 3.61, 4.12),
        (-8.02, 1.50, 3.64, 4.22),
        (-6.62, 1.38, 3.64, 4.14),
        (-5.84, 0.94, 3.54, 3.84),
    ), "HullLight", 0.022)

    for side in (-1.0, 1.0):
        tag = "L" if side < 0.0 else "R"
        bridge_windows(
            builder, "AftBridgeWindow-%s" % tag,
            side * 1.505, 3.88, -8.00, -6.62, 5, blue_every=3,
        )
        bridge_windows(
            builder, "AftTowerWindow-%s" % tag,
            side * 2.285, 3.25, -8.14, -6.35, 5, blue_every=4,
        )
        builder.box(
            "AftCitadelSidePlate-%s" % tag,
            (side * 2.945, 2.55, -7.72),
            (0.065, 0.34, 2.40), "HullBlue", bevel=0.010,
        )
        for index, z in enumerate((-8.42, -7.45, -6.48)):
            builder.box(
                "AftCitadelLamp-%s-%02d" % (tag, index),
                (side * (2.88 - (z + 9.0) * 0.03), 2.82, z),
                (0.052, 0.08, 0.20),
                "RingGlow" if index % 2 == 0 else "RingBlue",
                bevel=0.003,
            )

    builder.box(
        "AftBridgeFrontGlazing", (0.0, 3.86, -5.795),
        (1.52, 0.15, 0.055), "HotWindow", bevel=0.005,
    )
    builder.cylinder(
        "AftCitadelMast", (0.0, 4.62, -7.25),
        0.075, 1.05, "HullDark", segments=16, bevel=0.008,
    )
    builder.box(
        "AftCitadelMastSpine", (0.0, 4.83, -7.25),
        (0.16, 0.68, 0.12), "HullLight", bevel=0.008,
    )
    builder.box(
        "AftCitadelBeacon", (0.0, 5.18, -7.25),
        (0.075, 0.14, 0.075), "RingGlow", bevel=0.004,
    )

    # Midship fire-control block remains connected to the aft citadel by the
    # central causeway, but is lower so the aft bridge retains hierarchy.
    lofted_armor(builder, "MidCitadel_Base", (
        (-3.95, 1.92, 1.98, 2.48),
        (-2.85, 2.24, 2.01, 2.65),
        (0.20, 2.12, 2.02, 2.63),
        (1.52, 1.45, 1.97, 2.36),
    ), "HullDark", 0.028)
    lofted_armor(builder, "MidCitadel_Bridge", (
        (-3.15, 1.22, 2.56, 3.10),
        (-2.45, 1.42, 2.58, 3.25),
        (0.05, 1.32, 2.58, 3.18),
        (0.60, 0.86, 2.52, 2.83),
    ), "HullMid", 0.024)
    for side in (-1.0, 1.0):
        tag = "L" if side < 0.0 else "R"
        bridge_windows(
            builder, "MidBridgeWindow-%s" % tag,
            side * 1.425, 2.94, -2.35, 0.02, 5, blue_every=2,
        )
        for index, z in enumerate((-2.70, -0.40)):
            builder.box(
                "MidCitadelLamp-%s-%02d" % (tag, index),
                (side * 2.15, 2.43, z), (0.050, 0.075, 0.18),
                "RingBlue" if index == 0 else "RingGlow", bevel=0.003,
            )
    builder.box(
        "MidBridgeFrontGlazing", (0.0, 2.92, 0.615),
        (1.18, 0.13, 0.050), "HotWindow", bevel=0.004,
    )

    # Forward fire-control island is a low wedge merging into the rising bow.
    lofted_armor(builder, "ForwardControl_Base", (
        (3.75, 1.25, 1.83, 2.22),
        (4.55, 1.56, 1.88, 2.44),
        (6.25, 1.30, 1.73, 2.30),
        (7.22, 0.80, 1.42, 1.78),
    ), "HullMid", 0.025)
    lofted_armor(builder, "ForwardControl_Bridge", (
        (4.35, 0.82, 2.35, 2.78),
        (5.08, 1.02, 2.38, 2.92),
        (6.12, 0.76, 2.28, 2.72),
        (6.54, 0.46, 2.08, 2.34),
    ), "HullDark", 0.020)
    for side in (-1.0, 1.0):
        tag = "L" if side < 0.0 else "R"
        bridge_windows(
            builder, "ForwardBridgeWindow-%s" % tag,
            side * 1.025, 2.66, 4.48, 6.06, 4, blue_every=3,
        )
    builder.cylinder(
        "ForwardSensorMast", (0.0, 2.82, 5.45),
        0.065, 0.58, "HullDark", segments=14, bevel=0.006,
    )
    builder.box(
        "ForwardSensorBlade", (0.0, 3.00, 5.45),
        (0.12, 0.45, 0.08), "Silver", bevel=0.006,
    )
    builder.box(
        "ForwardSensorBeacon", (0.0, 3.24, 5.45),
        (0.075, 0.08, 0.075), "RingBlue", bevel=0.004,
    )


def heavy_turret(builder, name, x, z, scale, base_y, facing=1.0):
    # Ring base and chamfered rotating housing intersect the deck.
    builder.cylinder(
        name + "-Barbette", (x, base_y + 0.09, z),
        0.68 * scale, 0.18, "HullDark", segments=24, bevel=0.014,
    )
    v2.chamfer_block(
        builder, name + "-Housing", (x, base_y + 0.27, z),
        1.35 * scale, 1.46 * scale, 0.32 * scale,
        "HullMid", chamfer=0.18 * scale, top_scale=0.72, bevel=0.018,
    )
    v2.chamfer_block(
        builder, name + "-Mantlet", (x, base_y + 0.36, z + 0.43 * scale * facing),
        1.06 * scale, 0.72 * scale, 0.24 * scale,
        "HullLight", chamfer=0.13 * scale, top_scale=0.78, bevel=0.012,
    )
    for offset in (-0.24, 0.24):
        builder.box(
            "%s-Barrel-%s" % (name, "A" if offset < 0.0 else "B"),
            (x + offset * scale, base_y + 0.34, z + 1.22 * scale * facing),
            (0.070 * scale, 0.070 * scale, 1.45 * scale),
            "Silver", bevel=0.005,
        )
        builder.box(
            "%s-BarrelSleeve-%s" % (name, "A" if offset < 0.0 else "B"),
            (x + offset * scale, base_y + 0.34, z + 0.76 * scale * facing),
            (0.145 * scale, 0.145 * scale, 0.36 * scale),
            "HullDark", bevel=0.008,
        )


def build_top_armament(builder):
    progress("V3: building integrated superfiring batteries")
    heavy_turret(builder, "TurretA", -1.62, 6.78, 0.86, 1.82)
    heavy_turret(builder, "TurretB", 1.62, 6.78, 0.86, 1.82)
    heavy_turret(builder, "TurretC", -1.55, 2.95, 0.94, 2.06)
    heavy_turret(builder, "TurretD", 1.55, 2.95, 0.94, 2.06)

    # Aft centerline turret points over the stern.
    heavy_turret(builder, "TurretE", 0.0, -4.12, 0.82, 2.33, facing=-1.0)

    # Close-in mounts sit on the deck shoulders with the barrel root inside the
    # armored housing. No weapon is suspended outside the hull.
    for index, (side, z) in enumerate((
        (-1.0, -8.65), (1.0, -8.65),
        (-1.0, -0.35), (1.0, -0.35),
        (-1.0, 4.80), (1.0, 4.80),
    )):
        x = side * 2.45
        v2.chamfer_block(
            builder, "CIWS-%02d" % index, (x, 2.34, z),
            0.54, 0.66, 0.24, "HullDark",
            chamfer=0.09, top_scale=0.72, bevel=0.010,
        )
        builder.cylinder(
            "CIWSBarrel-%02d" % index, (x, 2.52, z + 0.42),
            0.050, 0.55, "Silver", segments=12,
            rotation=(math.pi * 0.5, 0.0, 0.0), bevel=0.004,
        )

    # Anchor lights are intentionally narrow rectangles and remain below the
    # bridge glazing so they cannot wash out tier separation.
    for side in (-1.0, 1.0):
        tag = "L" if side < 0.0 else "R"
        for index, z in enumerate((-8.80, -5.75, -2.65, 1.10, 4.10, 6.30)):
            x = side * (2.28 if abs(z) > 5.0 else 2.76)
            builder.box(
                "DorsalTaskLight-%s-%02d" % (tag, index),
                (x, 2.20, z), (0.16, 0.040, 0.24),
                "RingGlow" if index % 3 else "RingBlue", bevel=0.003,
            )


def build_bow(builder):
    progress("V3: building broad armored prow")
    for side in (-1.0, 1.0):
        tag = "L" if side < 0.0 else "R"
        for index, (z0, z1, y0, y1, level, material) in enumerate((
            (4.65, 7.65, 0.44, 1.20, 6, "HullMid"),
            (5.55, 9.10, -0.15, 0.66, 4, "HullDark"),
            (7.10, 10.25, 0.58, 1.10, 6, "HullLight"),
            (6.15, 10.80, -0.88, 0.03, 4, "HullBlue"),
        )):
            side_shell(
                builder, "BowArmor-%s-%02d" % (tag, index), side,
                z0, z1, y0, y1, material, level,
                outward=0.075, thickness=0.24, bevel=0.018,
            )

        for index, z in enumerate((7.20, 8.30, 9.35, 10.30)):
            x = side * (interpolate_station(z)[4] + 0.17)
            builder.box(
                "ProwLight-%s-%02d" % (tag, index),
                (x, 0.12, z), (0.042, 0.075, 0.28),
                "RingGlow" if index % 2 == 0 else "RingBlue", bevel=0.003,
            )

    # A recessed twin rail visually dominates the prow without floating.
    builder.box(
        "ProwRailTrench", (0.0, 0.76, 8.62),
        (0.42, 0.10, 5.05), "HullBlack", bevel=0.006,
    )
    for side in (-1.0, 1.0):
        builder.box(
            "ProwRail-%s" % ("L" if side < 0.0 else "R"),
            (side * 0.24, 0.82, 8.55),
            (0.12, 0.13, 4.72), "Silver", bevel=0.008,
        )

    # Ventral emitter is sunk into the keel and follows the hull taper.
    lofted_armor(builder, "VentralEmitterHousing", (
        (-1.80, 1.42, -2.76, -2.12),
        (0.15, 1.74, -2.90, -2.12),
        (2.80, 1.52, -2.72, -2.05),
        (4.05, 0.92, -2.30, -1.82),
    ), "HullDark", 0.025)
    for index in range(5):
        builder.box(
            "VentralEmitterLens-%02d" % index,
            (0.0, -2.925, -0.92 + index * 0.72),
            (1.05, 0.045, 0.34),
            "RingBlue" if index % 2 == 0 else "RingGlow", bevel=0.008,
        )


def build_stern(builder):
    progress("V3: building integrated four-nozzle engine bank")
    lofted_armor(builder, "SternArmoredEngineBlock", (
        (-10.20, 3.52, -2.18, 1.30),
        (-10.92, 3.38, -2.52, 1.05),
        (-11.38, 2.98, -2.78, 0.60),
    ), "HullDark", 0.035)
    builder.box(
        "SternUpperArmor", (0.0, 0.82, -10.82),
        (5.70, 0.48, 1.56), "HullMid", bevel=0.055,
    )
    builder.box(
        "SternLowerArmor", (0.0, -2.56, -10.86),
        (5.18, 0.42, 1.42), "HullLight", bevel=0.040,
    )

    # Coordinates are fixed by the runtime flame emitters.
    for tag, x in (("L", -2.898), ("R", 2.898)):
        for row, y in enumerate((-2.70, -1.80)):
            builder.box(
                "EngineHousing-%s-%d" % (tag, row),
                (x, y, -10.98), (1.58, 0.88, 1.28),
                "HullMid", bevel=0.070,
            )
            builder.cylinder(
                "EngineBell-%s-%d" % (tag, row),
                (x, y, -11.17), 0.72, 0.94, "HullDark",
                segments=36, bevel=0.022, radius_top=0.52,
            )
            builder.cylinder(
                "EngineInner-%s-%d" % (tag, row),
                (x, y, -11.46), 0.54, 0.14, "HullBlack",
                segments=36, bevel=0.008,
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

    for index in range(13):
        x = -2.34 + index * 0.39
        builder.box(
            "SternRadiator-%02d" % index, (x, 0.55, -10.94),
            (0.15, 0.48, 0.74),
            "HullBlue" if index % 3 else "Silver", bevel=0.008,
        )


def create_preview(scene):
    preview = bpy.data.collections.new("PREVIEW")
    scene.collection.children.link(preview)

    camera_data = bpy.data.cameras.new("PreviewCamera")
    camera = bpy.data.objects.new("PreviewCamera", camera_data)
    preview.objects.link(camera)
    camera.location = (-41.0, 25.0, 30.0)
    target = Vector((0.0, 0.15, 0.35))
    forward = (target - camera.location).normalized()
    right = forward.cross(Vector((0.0, 1.0, 0.0))).normalized()
    true_up = right.cross(forward).normalized()
    camera.matrix_world = Matrix.Translation(camera.location) @ Matrix((
        right, true_up, -forward,
    )).transposed().to_4x4()
    camera_data.lens = 52.0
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

    area_light("Key", 9800.0, 17.0, (0.76, 0.87, 1.0), (-24.0, 31.0, 22.0))
    area_light("Fill", 6200.0, 22.0, (0.68, 0.82, 1.0), (25.0, 7.0, 13.0))
    area_light("Rim", 5200.0, 14.0, (0.30, 0.56, 1.0), (10.0, 12.0, -31.0))
    area_light("Bounce", 2100.0, 20.0, (0.40, 0.56, 0.76), (4.0, -22.0, 9.0))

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
        background.inputs["Strength"].default_value = 0.28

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
    scene.view_settings.exposure = 0.78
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

    progress("V3: joining %d model objects" % len(builder.objects))
    ship = builder.join("SM_Dreadnought_Reforged")
    ship.show_name = False
    ship["variant_id"] = "reforged"
    ship["revision"] = "v3-armored-line-battleship"
    ship["source_reference"] = "res/星舰1.jpg"
    triangle_count = sum(len(poly.vertices) - 2 for poly in ship.data.polygons)
    dimensions = tuple(round(value, 3) for value in ship.dimensions)
    progress(
        "V3 complete: %d vertices, %d triangles, dimensions %s"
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
