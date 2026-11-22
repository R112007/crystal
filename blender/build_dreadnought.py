"""
Rebuild starship 1 from the orbital battleship reference image.

Run with:
    blender --background --python-exit-code 1 --python blender/build_dreadnought.py

Model convention:
    +X = starboard, +Y = dorsal, +Z = bow.

The exported collection is one connected-looking joined mesh. Every deck,
rib, rail, emitter, engine nozzle and light block intersects the hull or a
directly attached parent structure. Preview camera, planet and lights live in
PREVIEW and are ignored by the S3DF exporter.
"""

import math
from pathlib import Path

import bpy
from mathutils import Matrix, Vector


ROOT = Path(__file__).resolve().parents[1]
BLEND_PATH = ROOT / "blender" / "dreadnought.blend"
PREVIEW_PATH = ROOT / "build" / "dreadnought-preview.png"


def progress(message):
    print("[dreadnought] %s" % message, flush=True)


def srgb_to_linear(value):
    return value / 12.92 if value <= 0.04045 else ((value + 0.055) / 1.055) ** 2.4


def rgba(value):
    value = value.lstrip("#")
    return tuple(
        srgb_to_linear(int(value[index:index + 2], 16) / 255.0)
        for index in (0, 2, 4)
    ) + (1.0,)


def clear_scene():
    bpy.ops.object.select_all(action="SELECT")
    bpy.ops.object.delete(use_global=False)
    for collection in list(bpy.data.collections):
        bpy.data.collections.remove(collection)
    for material in list(bpy.data.materials):
        bpy.data.materials.remove(material)


def create_material(name, color, metallic=0.35, roughness=0.5, emission=0.0):
    material = bpy.data.materials.new(name)
    material.diffuse_color = rgba(color)
    material.use_nodes = True
    node = next(
        (item for item in material.node_tree.nodes
         if item.bl_idname == "ShaderNodeBsdfPrincipled"),
        None,
    )
    if node is None:
        raise RuntimeError("Blender did not create a Principled BSDF node")
    color_value = rgba(color)
    node.inputs["Base Color"].default_value = color_value
    node.inputs["Metallic"].default_value = metallic
    node.inputs["Roughness"].default_value = roughness
    if "Emission Color" in node.inputs:
        node.inputs["Emission Color"].default_value = color_value
    if "Emission Strength" in node.inputs:
        node.inputs["Emission Strength"].default_value = emission
    return material


def make_materials():
    return {
        "HullBlack": create_material("HullBlack", "080a0d", 0.52, 0.55),
        "HullDark": create_material("HullDark", "1b2026", 0.6, 0.47),
        "HullMid": create_material("HullMid", "4f5963", 0.62, 0.43),
        "HullLight": create_material("HullLight", "8d959e", 0.56, 0.38),
        "HullBlue": create_material("HullBlue", "374b5d", 0.48, 0.46),
        "Trim": create_material("Trim", "0d1014", 0.66, 0.38),
        "Gold": create_material("Gold", "b9c1c8", 0.72, 0.31),
        "Ceramic": create_material("Ceramic", "c4cbd0", 0.2, 0.3),
        "Copper": create_material("Copper", "9da7ae", 0.78, 0.32),
        "DeepBlue": create_material("DeepBlue", "172535", 0.56, 0.42),
        "CargoOrange": create_material("CargoOrange", "f4f7ff", 0.08, 0.26, 0.82),
        "WarmWindow": create_material("WarmWindow", "e8f1ff", 0.06, 0.23, 1.05),
        "HotWindow": create_material("HotWindow", "ffffff", 0.04, 0.2, 1.25),
        "TopLight": create_material("TopLight", "76828e", 0.18, 0.3),
        "RingGlow": create_material("RingGlow", "edf8ff", 0.08, 0.22, 1.35),
        "RingBlue": create_material("RingBlue", "43b9ff", 0.08, 0.2, 1.9),
        "EngineCyan": create_material("EngineCyan", "62c9ff", 0.08, 0.2, 4.4),
        "EngineCore": create_material("EngineCore", "efffff", 0.03, 0.15, 5.2),
        "PlasmaBlue": create_material("PlasmaBlue", "79d8ff", 0.05, 0.18, 4.7),
    }


# Longitudinal stations of the lower keel. Each tuple is:
# z, half width, lower Y, upper Y, chamfer.
KEEL_SECTIONS = (
    (-10.72, 2.78, -2.70, -1.42, 0.24),
    (-8.95, 3.12, -2.86, -1.55, 0.30),
    (-6.40, 3.08, -2.72, -1.12, 0.30),
    (-3.00, 3.12, -2.62, -0.82, 0.30),
    (0.80, 3.20, -2.53, -0.66, 0.31),
    (3.75, 3.02, -2.36, -0.60, 0.29),
    (6.25, 2.63, -2.08, -0.50, 0.25),
    (8.15, 1.76, -1.65, -0.34, 0.20),
    (9.75, 0.86, -1.08, -0.18, 0.13),
    (11.18, 0.20, -0.54, 0.02, 0.04),
)


def interpolation_tables():
    return (
        tuple((section[0], section[1]) for section in KEEL_SECTIONS),
        tuple((section[0], section[2]) for section in KEEL_SECTIONS),
        tuple((section[0], section[3]) for section in KEEL_SECTIONS),
    )


HALF_WIDTH, KEEL_BOTTOM, KEEL_TOP = interpolation_tables()


def interpolate(table, z):
    if z <= table[0][0]:
        return table[0][1]
    if z >= table[-1][0]:
        return table[-1][1]
    for index in range(len(table) - 1):
        z0, value0 = table[index]
        z1, value1 = table[index + 1]
        if z0 <= z <= z1:
            factor = (z - z0) / (z1 - z0)
            return value0 + (value1 - value0) * factor
    return table[-1][1]


class Builder:
    def __init__(self, collection, materials):
        self.collection = collection
        self.materials = materials
        self.objects = []

    def register(self, obj, name, material, bevel=0.0, bevel_segments=2,
                 smooth=False, apply_rotation=True):
        obj.name = name
        obj.data.materials.append(self.materials[material])
        for owner in list(obj.users_collection):
            owner.objects.unlink(obj)
        self.collection.objects.link(obj)
        if apply_rotation:
            bpy.context.view_layer.objects.active = obj
            obj.select_set(True)
            bpy.ops.object.transform_apply(location=False, rotation=True, scale=True)
            obj.select_set(False)
        if bevel > 0.0:
            modifier = obj.modifiers.new("Edge bevel", "BEVEL")
            modifier.width = bevel
            modifier.segments = bevel_segments
            modifier.limit_method = "ANGLE"
            modifier.angle_limit = math.radians(22.0)
            bpy.context.view_layer.objects.active = obj
            obj.select_set(True)
            bpy.ops.object.modifier_apply(modifier=modifier.name)
            obj.select_set(False)
        for polygon in obj.data.polygons:
            polygon.use_smooth = smooth
        self.objects.append(obj)
        if len(self.objects) % 100 == 0:
            progress("Registered %d model objects" % len(self.objects))
        return obj

    def box(self, name, location, dimensions, material, rotation=(0.0, 0.0, 0.0),
            bevel=0.0, bevel_segments=1, smooth=False):
        bpy.ops.mesh.primitive_cube_add(size=2.0, location=location, rotation=rotation)
        obj = bpy.context.object
        obj.scale = (
            dimensions[0] * 0.5,
            dimensions[1] * 0.5,
            dimensions[2] * 0.5,
        )
        return self.register(
            obj, name, material, bevel=bevel, bevel_segments=bevel_segments,
            smooth=smooth,
        )

    def loft(self, name, sections, material, bevel=0.0):
        vertices = []
        faces = []
        for z, half_width, bottom, top, chamfer in sections:
            vertices.extend([
                (-half_width * 0.78, bottom, z),
                (half_width * 0.78, bottom, z),
                (half_width, bottom + chamfer, z),
                (half_width, top - chamfer, z),
                (half_width * 0.76, top, z),
                (-half_width * 0.76, top, z),
                (-half_width, top - chamfer, z),
                (-half_width, bottom + chamfer, z),
            ])
        for index in range(len(sections) - 1):
            current = index * 8
            following = (index + 1) * 8
            for edge in range(8):
                nxt = (edge + 1) % 8
                faces.append((
                    current + edge,
                    current + nxt,
                    following + nxt,
                    following + edge,
                ))
        faces.append(tuple(reversed(range(8))))
        last = (len(sections) - 1) * 8
        faces.append(tuple(last + edge for edge in range(8)))
        mesh = bpy.data.meshes.new(name + "Mesh")
        mesh.from_pydata(vertices, [], faces)
        mesh.validate()
        mesh.update()
        obj = bpy.data.objects.new(name, mesh)
        self.collection.objects.link(obj)
        return self.register(obj, name, material, bevel=bevel,
                             bevel_segments=2, apply_rotation=False)

    def cylinder(self, name, location, radius, depth, material, segments=24,
                 rotation=(0.0, 0.0, 0.0), bevel=0.0, smooth=True,
                 radius_top=None):
        if radius_top is None or abs(radius_top - radius) < 1.0e-6:
            bpy.ops.mesh.primitive_cylinder_add(
                vertices=segments, radius=radius, depth=depth,
                location=location, rotation=rotation,
            )
        else:
            bpy.ops.mesh.primitive_cone_add(
                vertices=segments, radius1=radius, radius2=radius_top,
                depth=depth, location=location, rotation=rotation,
            )
        return self.register(
            bpy.context.object, name, material, bevel=bevel,
            bevel_segments=2, smooth=smooth,
        )

    def cylinder_between(self, name, start, end, radius, material,
                         segments=12, bevel=0.0, smooth=True):
        start = Vector(start)
        end = Vector(end)
        direction = end - start
        midpoint = (start + end) * 0.5
        bpy.ops.mesh.primitive_cylinder_add(
            vertices=segments, radius=radius, depth=direction.length,
            location=midpoint,
        )
        obj = bpy.context.object
        obj.rotation_mode = "QUATERNION"
        obj.rotation_quaternion = direction.to_track_quat("Z", "Y")
        return self.register(
            obj, name, material, bevel=bevel,
            bevel_segments=1, smooth=smooth,
        )

    def torus_z(self, name, location, major_radius, minor_radius, material,
                major_segments=48, minor_segments=8):
        bpy.ops.mesh.primitive_torus_add(
            major_radius=major_radius,
            minor_radius=minor_radius,
            major_segments=major_segments,
            minor_segments=minor_segments,
            location=location,
        )
        return self.register(bpy.context.object, name, material, smooth=True)

    def join(self, name):
        bpy.ops.object.select_all(action="DESELECT")
        for obj in self.objects:
            obj.select_set(True)
        bpy.context.view_layer.objects.active = self.objects[0]
        bpy.ops.object.join()
        ship = bpy.context.object
        ship.name = name
        bpy.context.scene.cursor.location = (0.0, 0.0, 0.0)
        bpy.ops.object.origin_set(type="ORIGIN_CURSOR", center="MEDIAN")
        bpy.ops.object.transform_apply(location=False, rotation=True, scale=True)
        bpy.ops.object.mode_set(mode="EDIT")
        bpy.ops.mesh.select_all(action="SELECT")
        bpy.ops.mesh.normals_make_consistent(inside=False)
        bpy.ops.object.mode_set(mode="OBJECT")
        ship["variant_id"] = "reforged"
        ship["source_reference"] = "res/星舰1.jpg"
        return ship


def build_hull(builder):
    progress("Building primary keel and armored belts")
    builder.loft("Hull_LowerKeel", KEEL_SECTIONS, "HullDark", bevel=0.035)

    middle_sections = (
        (-10.35, 2.92, -1.45, 0.20, 0.20),
        (-8.55, 3.23, -1.54, 0.35, 0.24),
        (-5.50, 3.22, -1.34, 0.45, 0.23),
        (-1.50, 3.31, -1.22, 0.52, 0.24),
        (2.80, 3.17, -1.13, 0.51, 0.23),
        (5.80, 2.79, -0.98, 0.46, 0.22),
        (7.80, 1.92, -0.73, 0.37, 0.18),
        (9.70, 0.93, -0.47, 0.26, 0.12),
        (11.08, 0.22, -0.18, 0.12, 0.04),
    )
    builder.loft("Hull_CentralBelt", middle_sections, "HullMid", bevel=0.035)

    upper_sections = (
        (-9.92, 2.54, 0.00, 0.64, 0.15),
        (-7.90, 2.84, 0.04, 0.78, 0.18),
        (-4.80, 2.96, 0.06, 0.88, 0.19),
        (-0.90, 3.00, 0.08, 0.93, 0.19),
        (3.40, 2.74, 0.08, 0.86, 0.18),
        (6.00, 2.28, 0.06, 0.75, 0.16),
        (7.90, 1.42, 0.03, 0.58, 0.13),
        (9.82, 0.66, -0.02, 0.34, 0.09),
        (10.92, 0.18, -0.06, 0.18, 0.03),
    )
    builder.loft("Hull_UpperArmor", upper_sections, "HullLight", bevel=0.03)

    # Continuous recessed belts on both flanks. These are intentionally dark
    # and deep so the layered side construction stays legible at game distance.
    for side in (-1.0, 1.0):
        tag = "S" if side < 0.0 else "P"
        for index, z in enumerate((
            -9.2, -7.5, -5.8, -4.1, -2.4, -0.7, 1.0, 2.7, 4.4, 6.1, 7.5,
        )):
            half_width = interpolate(HALF_WIDTH, z)
            builder.box(
                "SideRecess-%s-%02d" % (tag, index),
                (side * (half_width + 0.015), -1.02, z),
                (0.18, 0.64, 1.48 if z < 7.3 else 1.12),
                "HullBlack",
                bevel=0.018,
            )

        # Long rails step through the tapered planform instead of floating as
        # one straight beam outside the narrowing bow.
        for index in range(17):
            z = -9.15 + index * 1.02
            half_width = interpolate(HALF_WIDTH, z)
            builder.box(
                "LongitudinalRailLower-%s-%02d" % (tag, index),
                (side * (half_width + 0.055), -1.53, z),
                (0.24, 0.22, 1.02),
                "Gold" if index % 3 else "HullLight",
                bevel=0.018,
            )
            builder.box(
                "LongitudinalRailUpper-%s-%02d" % (tag, index),
                (side * (half_width + 0.045), 0.34, z),
                (0.22, 0.20, 1.02),
                "HullLight" if index % 4 else "Trim",
                bevel=0.016,
            )

        # Vertical armor ribs and paired internal stiffeners.
        for index in range(21):
            z = -8.75 + index * 0.80
            half_width = interpolate(HALF_WIDTH, z)
            builder.box(
                "SideArmorRib-%s-%02d" % (tag, index),
                (side * (half_width + 0.045), -0.66, z),
                (0.28, 1.84, 0.19),
                "HullLight" if index % 5 == 0 else "HullMid",
                bevel=0.018,
            )
            builder.box(
                "SideRibFoot-%s-%02d" % (tag, index),
                (side * (half_width + 0.075), -1.52, z),
                (0.25, 0.22, 0.46),
                "Trim",
                bevel=0.012,
            )
            if index % 2 == 0:
                builder.cylinder_between(
                    "SideBrace-%s-%02d" % (tag, index),
                    (
                        side * (half_width + 0.055),
                        -1.45,
                        z - 0.28,
                    ),
                    (
                        side * (half_width + 0.055),
                        0.28,
                        z + 0.28,
                    ),
                    0.045,
                    "Trim",
                    segments=8,
                )

        # Eight recessed service bays per side, each with a connected frame.
        for index, z in enumerate((-7.55, -5.35, -3.15, -0.95, 1.25, 3.45, 5.15, 6.55)):
            half_width = interpolate(HALF_WIDTH, z)
            outer_x = side * (half_width + 0.085)
            builder.box(
                "HangarBelly-%s-%02d" % (tag, index),
                (outer_x, -0.92, z),
                (0.11, 0.70, 1.34),
                "DeepBlue",
                bevel=0.012,
            )
            for offset in (-0.74, 0.74):
                builder.box(
                    "HangarFrameZ-%s-%02d-%+d" % (tag, index, 0 if offset < 0 else 1),
                    (outer_x, -0.92, z + offset),
                    (0.22, 0.92, 0.16),
                    "HullLight",
                    bevel=0.012,
                )
            for offset in (-0.42, 0.42):
                builder.box(
                    "HangarFrameY-%s-%02d-%+d" % (tag, index, 0 if offset < 0 else 1),
                    (outer_x, -0.92 + offset, z),
                    (0.22, 0.16, 1.48),
                    "HullMid",
                    bevel=0.012,
                )
            if index % 2 == 0:
                builder.box(
                    "HangarDoorLight-%s-%02d" % (tag, index),
                    (side * (half_width + 0.145), -0.55, z),
                    (0.06, 0.10, 0.48),
                    "RingGlow",
                    bevel=0.008,
                )

        # Layered side modules and inspection panels.
        for index in range(22):
            z = -8.65 + index * 0.78
            half_width = interpolate(HALF_WIDTH, z)
            builder.box(
                "SideModule-%s-%02d" % (tag, index),
                (side * (half_width - 0.02), 0.63, z),
                (0.44, 0.30, 0.58),
                "HullMid" if index % 4 else "Ceramic",
                bevel=0.014,
            )
            builder.box(
                "InspectionPanel-%s-%02d" % (tag, index),
                (side * (half_width + 0.105), -1.98, z),
                (0.10, 0.34, 0.50),
                "HullBlue" if index % 3 else "Trim",
                bevel=0.01,
            )


def build_decks(builder):
    progress("Building stepped dorsal decks")
    deck_sections = (
        (-9.80, 2.26, 0.58, 0.86, 0.12),
        (-7.40, 2.58, 0.60, 0.96, 0.14),
        (-3.20, 2.72, 0.61, 1.03, 0.15),
        (1.60, 2.60, 0.60, 1.04, 0.14),
        (4.70, 2.26, 0.56, 0.98, 0.13),
        (6.70, 1.72, 0.48, 0.86, 0.11),
        (8.50, 0.88, 0.31, 0.62, 0.08),
        (10.20, 0.16, 0.12, 0.25, 0.025),
    )
    builder.loft("DorsalDeck_Base", deck_sections, "HullDark", bevel=0.025)

    # Central navigation and equipment plateau.
    builder.box(
        "DorsalDeck_CenterPlate", (0.0, 1.12, -1.75),
        (2.62, 0.46, 14.30), "HullMid", bevel=0.04, bevel_segments=2,
    )
    builder.box(
        "DorsalDeck_CenterPlateUpper", (0.0, 1.42, -1.30),
        (1.92, 0.34, 11.90), "HullDark", bevel=0.03,
    )
    builder.box(
        "DorsalDeck_CentralTrench", (0.0, 1.61, -1.10),
        (0.48, 0.12, 9.90), "HullBlack", bevel=0.012,
    )
    builder.box(
        "DorsalDeck_CentralRailLeft", (-0.52, 1.60, -0.60),
        (0.12, 0.12, 10.60), "Gold", bevel=0.012,
    )
    builder.box(
        "DorsalDeck_CentralRailRight", (0.52, 1.60, -0.60),
        (0.12, 0.12, 10.60), "Gold", bevel=0.012,
    )

    # Raised deck-edge rails and repeated transverse cover plates.
    for side in (-1.0, 1.0):
        tag = "L" if side < 0.0 else "R"
        builder.box(
            "DeckEdgeRail-%s" % tag, (side * 2.28, 1.02, -1.25),
            (0.22, 0.20, 15.30), "HullLight", bevel=0.018,
        )
        builder.box(
            "DeckEdgeInner-%s" % tag, (side * 1.90, 0.91, -0.90),
            (0.12, 0.12, 14.30), "Trim", bevel=0.012,
        )
        for index in range(17):
            z = -8.30 + index * 0.90
            builder.box(
                "DeckTransversePanel-%s-%02d" % (tag, index),
                (side * 1.44, 1.29, z),
                (1.08, 0.10, 0.52),
                "HullLight" if index % 4 == 0 else "HullMid",
                bevel=0.012,
            )
            builder.box(
                "DeckPanelInset-%s-%02d" % (tag, index),
                (side * 1.44, 1.355, z),
                (0.72, 0.05, 0.25),
                "HullBlue" if index % 3 else "Trim",
                bevel=0.006,
            )

    # Seven low armor terraces keep the dorsal surface dense but not tall.
    for index in range(7):
        z = -7.90 + index * 2.34
        width = 2.55 - abs(z + 1.0) * 0.075
        builder.box(
            "DorsalTerrace-%02d" % index, (0.0, 1.64, z),
            (width, 0.17, 1.48), "HullDark" if index % 2 else "HullMid",
            bevel=0.025,
        )
        builder.box(
            "DorsalTerraceInset-%02d" % index, (0.0, 1.735, z),
            (max(0.9, width - 0.68), 0.06, 1.04), "HullBlack",
            bevel=0.012,
        )


def build_superstructures(builder):
    progress("Building bridge islands and connected sensor masts")

    # Forward command wedge.
    builder.box(
        "ForwardBridge-Base", (0.0, 1.61, 5.85),
        (2.38, 0.40, 2.35), "HullMid", bevel=0.045, bevel_segments=2,
    )
    builder.box(
        "ForwardBridge-Mid", (0.0, 1.91, 5.92),
        (1.82, 0.36, 1.76), "HullDark", bevel=0.035,
    )
    builder.box(
        "ForwardBridge-Crown", (0.0, 2.18, 5.98),
        (1.24, 0.25, 1.14), "HullLight", bevel=0.03,
    )
    builder.box(
        "ForwardBridge-WindowForward", (0.0, 2.04, 6.86),
        (0.72, 0.18, 0.12), "HotWindow", bevel=0.008,
    )
    for side in (-1.0, 1.0):
        builder.box(
            "ForwardBridge-SideWindow-%s" % ("L" if side < 0.0 else "R"),
            (side * 0.92, 2.02, 6.16), (0.12, 0.16, 0.62),
            "WarmWindow", bevel=0.008,
        )

    # Main midship command island.
    builder.box(
        "CommandIsland-Base", (0.0, 1.60, -1.10),
        (2.10, 0.38, 2.12), "HullMid", bevel=0.045,
    )
    builder.box(
        "CommandIsland-Upper", (0.0, 1.90, -1.05),
        (1.54, 0.36, 1.56), "HullDark", bevel=0.035,
    )
    builder.box(
        "CommandIsland-Bridge", (0.0, 2.17, -0.78),
        (1.12, 0.26, 0.82), "HullLight", bevel=0.025,
    )
    builder.box(
        "CommandIsland-Window", (0.0, 2.08, 0.22),
        (0.64, 0.14, 0.10), "HotWindow", bevel=0.006,
    )

    # Rear engineering control block.
    builder.box(
        "EngineeringBridge-Base", (0.0, 1.57, -6.25),
        (1.82, 0.32, 1.86), "HullMid", bevel=0.04,
    )
    builder.box(
        "EngineeringBridge-Upper", (0.0, 1.84, -6.20),
        (1.18, 0.28, 1.20), "HullDark", bevel=0.03,
    )

    # Masts and antennae are rooted in the command islands.
    mast_specs = (
        ("ForwardMast", -0.24, 5.82, 2.95),
        ("CommandMast", 0.10, -1.08, 3.28),
        ("EngineeringMast", -0.16, -6.20, 2.82),
    )
    for name, x, z, top in mast_specs:
        builder.cylinder(
            name + "-Collar", (x, 2.34, z), 0.115, 0.22,
            "HullLight", segments=12, rotation=(math.pi * 0.5, 0.0, 0.0),
        )
        builder.cylinder_between(
            name + "-Spire", (x, 2.32, z), (x, top, z),
            0.045, "Gold", segments=8,
        )
        builder.cylinder(
            name + "-Beacon", (x, top + 0.08, z), 0.10, 0.16,
            "RingGlow", segments=12, rotation=(math.pi * 0.5, 0.0, 0.0),
        )


def build_top_details(builder):
    progress("Adding industrial deck machinery and embedded panels")

    # Deterministic rows of service modules. Every block penetrates the deck by
    # at least 0.02 and varies by row rather than turning into random clutter.
    for row, z in enumerate((
        -8.20, -7.35, -6.50, -5.65, -4.80, -3.95, -3.10, -2.25,
        -1.40, -0.55, 0.30, 1.15, 2.00, 2.85, 3.70, 4.55, 5.35, 6.20, 7.05,
    )):
        for side in (-1.0, 1.0):
            tag = "L" if side < 0.0 else "R"
            lateral = 1.05 + 0.10 * math.sin(row * 1.7 + side)
            length = 0.50 + 0.12 * (row % 3)
            height = 0.14 + 0.09 * ((row + (0 if side < 0.0 else 1)) % 4)
            builder.box(
                "TopMachine-%s-%02d" % (tag, row),
                (side * lateral, 1.49 + height * 0.5, z),
                (0.58, height, length),
                "HullMid" if (row + (side > 0.0)) % 3 else "HullLight",
                bevel=0.015,
            )
            if row % 2 == 0:
                builder.box(
                    "TopMachineCap-%s-%02d" % (tag, row),
                    (side * lateral, 1.49 + height + 0.035, z),
                    (0.34, 0.07, max(0.20, length - 0.18)),
                    "Trim" if row % 4 else "Gold",
                    bevel=0.008,
                )

        # Cross-deck equipment bridges visually tie the left and right rows.
        if row % 3 == 1:
            builder.box(
                "TopCrossBridge-%02d" % row,
                (0.0, 1.55, z),
                (2.32, 0.15, 0.26), "HullDark", bevel=0.014,
            )

    # Dense small vents and armored access panels along both edges.
    for side in (-1.0, 1.0):
        tag = "L" if side < 0.0 else "R"
        for index in range(26):
            z = -8.55 + index * 0.67
            builder.box(
                "DeckVent-%s-%02d" % (tag, index),
                (side * 1.92, 1.18, z),
                (0.32, 0.09, 0.24),
                "HullBlack",
                bevel=0.006,
            )
            if index % 3 == 0:
                builder.box(
                    "DeckVentLip-%s-%02d" % (tag, index),
                    (side * 1.92, 1.235, z),
                    (0.20, 0.045, 0.13),
                    "Copper",
                    bevel=0.004,
                )

    # Pipes and conduit runs stay inside the deck trench and terminate in
    # connected junction boxes.
    for side in (-1.0, 1.0):
        tag = "L" if side < 0.0 else "R"
        builder.cylinder_between(
            "MainConduit-%s" % tag,
            (side * 0.78, 1.72, -6.80),
            (side * 0.78, 1.72, 5.60),
            0.07, "Copper", segments=10,
        )
        for index in range(7):
            z = -6.30 + index * 1.90
            builder.box(
                "ConduitJunction-%s-%02d" % (tag, index),
                (side * 0.78, 1.67, z),
                (0.24, 0.24, 0.34), "HullDark", bevel=0.014,
            )

    # Precision radiator banks toward the stern.
    for side in (-1.0, 1.0):
        for index in range(5):
            z = -8.55 + index * 0.52
            builder.box(
                "Radiator-%s-%02d" % ("L" if side < 0.0 else "R", index),
                (side * 1.18, 1.78, z),
                (0.76, 0.16, 0.11), "HullBlue", bevel=0.006,
            )


def build_bow(builder):
    progress("Building bow wedge, forward batteries and ventral emitter")

    bow_sections = (
        (6.55, 2.28, -0.92, 0.72, 0.16),
        (7.45, 1.94, -0.80, 0.60, 0.14),
        (8.45, 1.42, -0.62, 0.42, 0.11),
        (9.45, 0.82, -0.42, 0.26, 0.08),
        (10.45, 0.34, -0.22, 0.13, 0.04),
        (11.35, 0.06, -0.08, 0.05, 0.01),
    )
    builder.loft("BowWedge", bow_sections, "HullLight", bevel=0.02)

    # Converging longitudinal armor strips emphasize the dagger bow.
    for side in (-1.0, 1.0):
        for index in range(5):
            z0 = 6.65 + index * 0.88
            z1 = z0 + 0.92
            x0 = side * (interpolate(HALF_WIDTH, z0) - 0.18)
            x1 = side * (interpolate(HALF_WIDTH, z1) - 0.12)
            builder.cylinder_between(
                "BowArmorStrip-%s-%02d" % ("L" if side < 0.0 else "R", index),
                (x0, 0.86 - index * 0.11, z0),
                (x1, 0.72 - index * 0.11, z1),
                0.075, "Gold" if index % 2 == 0 else "HullMid", segments=8,
            )

    # Forward dorsal rail and two inset battery housings.
    builder.box(
        "BowDorsalTrench", (0.0, 0.54, 8.30),
        (0.58, 0.12, 4.55), "HullBlack", bevel=0.012,
    )
    for side in (-1.0, 1.0):
        builder.box(
            "BowBatteryHousing-%s" % ("L" if side < 0.0 else "R"),
            (side * 0.88, 0.58, 7.05),
            (0.64, 0.24, 1.72), "HullDark", bevel=0.025,
        )
        for index in range(4):
            builder.box(
                "BowBatteryBarrel-%s-%02d" % ("L" if side < 0.0 else "R", index),
                (side * (0.66 + index * 0.12), 0.58, 8.08),
                (0.075, 0.09, 1.12), "HullLight", bevel=0.006,
            )

    # Ventral main-emitter housing, integrated into the keel.
    builder.box(
        "VentralEmitterHousing", (0.0, -2.79, 1.55),
        (2.56, 0.44, 3.50), "HullDark", bevel=0.055, bevel_segments=2,
    )
    builder.box(
        "VentralEmitterArmor", (0.0, -2.98, 1.55),
        (1.92, 0.16, 2.78), "HullMid", bevel=0.03,
    )
    for index in range(5):
        builder.box(
            "VentralEmitterLens-%02d" % index,
            (0.0, -3.075, -0.02 + index * 0.72),
            (1.22, 0.075, 0.36),
            "RingBlue" if index % 2 == 0 else "RingGlow",
            bevel=0.012,
        )
    for index in range(7):
        z = 0.00 + index * 0.50
        builder.box(
            "VentralEmitterRib-%02d" % index,
            (0.0, -2.86, z),
            (2.92, 0.14, 0.10), "Gold", bevel=0.008,
        )

    # Paired forward running lamps, embedded in the converging prow.
    for side in (-1.0, 1.0):
        for index in range(4):
            z = 7.10 + index * 0.72
            x = side * max(0.14, interpolate(HALF_WIDTH, z) - 0.26)
            builder.box(
                "BowLight-%s-%02d" % ("L" if side < 0.0 else "R", index),
                (x, 0.26, z),
                (0.09, 0.08, 0.32),
                "RingGlow" if index % 2 == 0 else "RingBlue",
                bevel=0.006,
            )


def build_stern(builder):
    progress("Building four connected stern engines")

    builder.box(
        "SternEngineBlock", (0.0, -2.10, -10.38),
        (6.42, 1.48, 1.48), "HullDark", bevel=0.08, bevel_segments=2,
    )
    builder.box(
        "SternEngineBlockTop", (0.0, -1.20, -9.82),
        (5.58, 0.62, 1.56), "HullMid", bevel=0.06, bevel_segments=2,
    )
    builder.box(
        "SternEngineArmor", (0.0, -2.92, -10.20),
        (6.10, 0.28, 1.84), "HullLight", bevel=0.04,
    )

    # These coordinates exactly match SpaceFleetRenderer's four flame origins.
    for side, x in ((-1.0, -2.898), (1.0, 2.898)):
        tag = "L" if side < 0.0 else "R"
        for row, y in enumerate((-2.70, -1.80)):
            builder.box(
                "EngineHousing-%s-%d" % (tag, row),
                (x, y, -10.78),
                (1.42, 0.82, 1.22), "HullMid", bevel=0.06,
            )
            builder.cylinder(
                "EngineBell-%s-%d" % (tag, row),
                (x, y, -11.05), 0.70, 0.94, "HullDark",
                segments=32, bevel=0.025, radius_top=0.49,
            )
            builder.cylinder(
                "EngineInner-%s-%d" % (tag, row),
                (x, y, -11.45), 0.52, 0.16, "HullBlack",
                segments=32, bevel=0.012,
            )
            builder.torus_z(
                "EngineGlowRing-%s-%d" % (tag, row),
                (x, y, -11.505), 0.43, 0.045,
                "EngineCyan", major_segments=40, minor_segments=7,
            )
            builder.cylinder(
                "EngineCore-%s-%d" % (tag, row),
                (x, y, -11.49), 0.29, 0.10, "EngineCore",
                segments=32, bevel=0.0,
            )
            for fin in range(4):
                angle = fin * math.tau / 4.0
                builder.box(
                    "EngineFin-%s-%d-%d" % (tag, row, fin),
                    (
                        x + math.cos(angle) * 0.82,
                        y + math.sin(angle) * 0.82,
                        -10.82,
                    ),
                    (0.16, 0.16, 0.66),
                    "Gold" if fin == 0 else "HullLight",
                    rotation=(0.0, 0.0, angle),
                    bevel=0.012,
                )

    # Stern radiator grid and upper engine-control housings.
    for index in range(14):
        x = -2.45 + index * 0.38
        builder.box(
            "SternRadiator-%02d" % index,
            (x, 0.02, -10.93), (0.16, 0.56, 0.84),
            "HullBlue" if index % 3 else "Gold", bevel=0.012,
        )


def build_navigation_lights(builder):
    progress("Embedding rectangular navigation lights")

    # Port/starboard navigation lights are rectangular and fully inset.
    builder.box(
        "NavPort", (-3.10, -0.38, 2.80), (0.14, 0.20, 0.54),
        "RingBlue", bevel=0.012,
    )
    builder.box(
        "NavStarboard", (3.10, -0.38, 2.80), (0.14, 0.20, 0.54),
        "RingGlow", bevel=0.012,
    )

    # Alternating white/blue rectangular deck-edge lamps. They follow the
    # tapered superstructure and are not continuous neon lines.
    for side in (-1.0, 1.0):
        tag = "L" if side < 0.0 else "R"
        for index in range(17):
            z = -8.30 + index * 0.92
            if -2.25 < z < 0.15:
                x = side * 1.26
            else:
                x = side * 1.78
            builder.box(
                "DeckEdgeLamp-%s-%02d" % (tag, index),
                (x, 1.19, z),
                (0.18, 0.09, 0.38),
                "RingGlow" if index % 2 == 0 else "RingBlue",
                bevel=0.008,
            )

    # Small window blocks embedded in the bridge islands.
    for side in (-1.0, 1.0):
        for z in (5.46, 5.86, 6.26):
            builder.box(
                "BridgeWindow-%s-%s" % ("L" if side < 0.0 else "R", str(z).replace(".", "_")),
                (side * 1.01, 2.00, z), (0.08, 0.13, 0.24),
                "WarmWindow", bevel=0.004,
            )
        for z in (-1.62, -1.18, -0.74):
            builder.box(
                "CommandWindow-%s-%s" % ("L" if side < 0.0 else "R", str(z).replace(".", "_")),
                (side * 0.82, 1.98, z), (0.07, 0.11, 0.20),
                "WarmWindow", bevel=0.004,
            )


def create_preview(scene):
    preview = bpy.data.collections.new("PREVIEW")
    scene.collection.children.link(preview)

    camera_data = bpy.data.cameras.new("PreviewCamera")
    camera = bpy.data.objects.new("PreviewCamera", camera_data)
    preview.objects.link(camera)
    camera.location = (-40.0, 20.0, 24.0)
    target = Vector((0.0, -0.25, -0.35))
    forward = (target - camera.location).normalized()
    right = forward.cross(Vector((0.0, 1.0, 0.0))).normalized()
    true_up = right.cross(forward).normalized()
    camera.matrix_world = Matrix.Translation(camera.location) @ Matrix((
        right,
        true_up,
        -forward,
    )).transposed().to_4x4()
    camera_data.lens = 55.0
    scene.camera = camera

    key_data = bpy.data.lights.new("Key", "AREA")
    key_data.energy = 5200.0
    key_data.shape = "DISK"
    key_data.size = 15.0
    key_data.color = (0.69, 0.82, 1.0)
    key = bpy.data.objects.new("Key", key_data)
    preview.objects.link(key)
    key.location = (-21.0, 26.0, 19.0)
    key.rotation_euler = (target - key.location).to_track_quat("-Z", "Y").to_euler()

    rim_data = bpy.data.lights.new("Rim", "AREA")
    rim_data.energy = 3600.0
    rim_data.size = 12.0
    rim_data.color = (0.33, 0.58, 1.0)
    rim = bpy.data.objects.new("Rim", rim_data)
    preview.objects.link(rim)
    rim.location = (16.0, 4.0, -27.0)
    rim.rotation_euler = (target - rim.location).to_track_quat("-Z", "Y").to_euler()

    fill_data = bpy.data.lights.new("Fill", "AREA")
    fill_data.energy = 2200.0
    fill_data.size = 18.0
    fill_data.color = (0.74, 0.84, 1.0)
    fill = bpy.data.objects.new("Fill", fill_data)
    preview.objects.link(fill)
    fill.location = (20.0, -7.0, 12.0)
    fill.rotation_euler = (target - fill.location).to_track_quat("-Z", "Y").to_euler()

    world = scene.world or bpy.data.worlds.new("World")
    scene.world = world
    world.use_nodes = True
    background = next(
        (node for node in world.node_tree.nodes if node.bl_idname == "ShaderNodeBackground"),
        None,
    )
    if background is not None:
        background.inputs["Color"].default_value = (0.0018, 0.0035, 0.008, 1.0)
        background.inputs["Strength"].default_value = 0.20

    scene.render.resolution_x = 1400
    scene.render.resolution_y = 800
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
    scene.view_settings.exposure = 0.7
    try:
        scene.view_settings.look = "AgX - Medium High Contrast"
    except TypeError:
        pass
    try:
        scene.render.image_settings.color_mode = "RGBA"
    except TypeError:
        pass


def build_dreadnought():
    clear_scene()
    scene = bpy.context.scene
    scene.unit_settings.system = "METRIC"
    scene.unit_settings.scale_length = 1.0

    collection = bpy.data.collections.new("DREADNOUGHT")
    scene.collection.children.link(collection)
    materials = make_materials()
    builder = Builder(collection, materials)

    build_hull(builder)
    build_decks(builder)
    build_superstructures(builder)
    build_top_details(builder)
    build_bow(builder)
    build_stern(builder)
    build_navigation_lights(builder)

    progress("Joining %d model objects" % len(builder.objects))
    ship = builder.join("SM_Dreadnought_Reforged")
    ship.show_name = False
    triangle_count = sum(len(poly.vertices) - 2 for poly in ship.data.polygons)
    progress(
        "Model complete: %d vertices, %d triangles, %d materials"
        % (len(ship.data.vertices), triangle_count, len(ship.data.materials))
    )

    create_preview(scene)
    bpy.ops.wm.save_as_mainfile(filepath=str(BLEND_PATH))
    progress("Saved %s" % BLEND_PATH)

    PREVIEW_PATH.parent.mkdir(parents=True, exist_ok=True)
    progress("Rendering %s" % PREVIEW_PATH)
    bpy.ops.render.render(write_still=True)
    progress("Rendered %s" % PREVIEW_PATH)


if __name__ == "__main__":
    build_dreadnought()
