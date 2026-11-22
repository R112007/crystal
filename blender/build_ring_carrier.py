"""
Rebuild the orbital ring carrier from scratch.

Run with:
    blender --background --python-exit-code 1 --python blender/build_ring_carrier.py

The generated model follows Crystal's model convention:
    +X = right, +Y = up, +Z = forward.

The ship is one joined export mesh. The PREVIEW collection only contains a
camera and lights and is ignored by the S3DF exporter.
"""

import math
from pathlib import Path

import bpy
from mathutils import Vector


ROOT = Path(__file__).resolve().parents[1]
BLEND_PATH = ROOT / "blender" / "ring-carrier.blend"
PREVIEW_PATH = ROOT / "build" / "ring-carrier-preview.png"


def progress(message):
    print("[ring-carrier] %s" % message, flush=True)


def srgb_to_linear(value):
    return value / 12.92 if value <= 0.04045 else ((value + 0.055) / 1.055) ** 2.4


def rgba(value):
    value = value.lstrip("#")
    return tuple(srgb_to_linear(int(value[index:index + 2], 16) / 255.0)
                 for index in (0, 2, 4)) + (1.0,)


def clear_scene():
    bpy.ops.object.select_all(action="SELECT")
    bpy.ops.object.delete(use_global=False)
    for collection in list(bpy.data.collections):
        bpy.data.collections.remove(collection)
    for material in list(bpy.data.materials):
        bpy.data.materials.remove(material)


def create_material(name, color, metallic=0.25, roughness=0.58, emission=0.0):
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
        "HullBlack": create_material("HullBlack", "080a0d", 0.5, 0.42),
        "HullDark": create_material("HullDark", "1b2026", 0.46, 0.46),
        "HullMid": create_material("HullMid", "41484f", 0.34, 0.52),
        "HullLight": create_material("HullLight", "a6abb0", 0.48, 0.4),
        "HullBlue": create_material("HullBlue", "38444d", 0.38, 0.5),
        "Trim": create_material("Trim", "0d1014", 0.56, 0.36),
        # Legacy palette names are kept so existing .blend files and the S3DF
        # exporter remain compatible. All warm accents on starship 2 are now
        # neutral white or cool silver.
        "Gold": create_material("Gold", "d9dee3", 0.66, 0.3),
        "Ceramic": create_material("Ceramic", "c9ced0", 0.18, 0.28),
        "Copper": create_material("Copper", "c4cbd1", 0.72, 0.32),
        "DeepBlue": create_material("DeepBlue", "22384d", 0.4, 0.44),
        "CargoOrange": create_material("CargoOrange", "ffffff", 0.15, 0.35, 0.9),
        "WarmWindow": create_material("WarmWindow", "f8faff", 0.05, 0.24, 1.0),
        "HotWindow": create_material("HotWindow", "ffffff", 0.04, 0.2, 1.25),
        # The dark cool-silver fixture color is intentionally distinct from
        # the emissive lamp-band materials. It marks physical lamp housings
        # without making broad deck surfaces bloom.
        "TopLight": create_material("TopLight", "8793a3", 0.12, 0.32, 0.0),
        "RingGlow": create_material("RingGlow", "edf8ff", 0.08, 0.24, 1.25),
        "RingBlue": create_material("RingBlue", "32b8ff", 0.08, 0.22, 1.8),
        "EngineCyan": create_material("EngineCyan", "62c9ff", 0.08, 0.22, 4.2),
        "EngineCore": create_material("EngineCore", "efffff", 0.03, 0.16, 5.0),
        "PlasmaBlue": create_material("PlasmaBlue", "79d8ff", 0.05, 0.2, 4.5),
    }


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
            modifier.angle_limit = math.radians(24.0)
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
            bevel=0.0, smooth=False):
        bpy.ops.mesh.primitive_cube_add(size=2.0, location=location, rotation=rotation)
        obj = bpy.context.object
        obj.scale = (dimensions[0] * 0.5, dimensions[1] * 0.5, dimensions[2] * 0.5)
        return self.register(obj, name, material, bevel=bevel, smooth=smooth)

    def cylinder(self, name, location, radius, depth, material, segments=24,
                 rotation=(0.0, 0.0, 0.0), bevel=0.0, smooth=True, radius_top=None):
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
        return self.register(bpy.context.object, name, material, bevel=bevel, smooth=smooth)

    def cylinder_y(self, name, y, radius, depth, material, segments=32,
                   bevel=0.0, smooth=True, radius_top=None):
        return self.cylinder(
            name, (0.0, y, 0.0), radius, depth, material,
            segments=segments, rotation=(math.pi * 0.5, 0.0, 0.0),
            bevel=bevel, smooth=smooth, radius_top=radius_top,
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
        return self.register(obj, name, material, bevel=bevel, smooth=smooth)

    def annulus(self, name, y, inner, outer, height, material, segments=96):
        vertices = []
        faces = []
        half = height * 0.5
        for index in range(segments):
            angle = index * math.tau / segments
            c = math.cos(angle)
            s = math.sin(angle)
            vertices.extend([
                (c * inner, y - half, s * inner),
                (c * inner, y + half, s * inner),
                (c * outer, y - half, s * outer),
                (c * outer, y + half, s * outer),
            ])
        for index in range(segments):
            nxt = (index + 1) % segments
            b0 = index * 4
            b1 = nxt * 4
            faces.extend([
                (b0 + 1, b1 + 1, b1 + 3, b0 + 3),
                (b0 + 2, b1 + 2, b1 + 0, b0 + 0),
                (b0 + 2, b0 + 3, b1 + 3, b1 + 2),
                (b0 + 0, b1 + 0, b1 + 1, b0 + 1),
            ])
        mesh = bpy.data.meshes.new(name + "Mesh")
        mesh.from_pydata(vertices, [], faces)
        mesh.update()
        obj = bpy.data.objects.new(name, mesh)
        self.collection.objects.link(obj)
        return self.register(obj, name, material, apply_rotation=False)

    def annulus_arc(self, name, y, inner, outer, height, material,
                    start_angle, end_angle, segments=8):
        if end_angle <= start_angle or segments < 1:
            raise ValueError("annulus_arc requires a positive angle range and segment count")

        vertices = []
        faces = []
        half = height * 0.5
        for index in range(segments + 1):
            angle = start_angle + (end_angle - start_angle) * index / segments
            c = math.cos(angle)
            s = math.sin(angle)
            vertices.extend([
                (c * inner, y - half, s * inner),
                (c * inner, y + half, s * inner),
                (c * outer, y - half, s * outer),
                (c * outer, y + half, s * outer),
            ])
        for index in range(segments):
            current = index * 4
            following = (index + 1) * 4
            faces.extend([
                (current + 1, following + 1, following + 3, current + 3),
                (current + 2, following + 2, following + 0, current + 0),
                (current + 2, current + 3, following + 3, following + 2),
                (current + 0, following + 0, following + 1, current + 1),
            ])

        # Close both ends so the wider, clearly separated color segments still
        # read as solid inset light bars instead of open shells.
        last = segments * 4
        faces.extend([
            (0, 2, 3, 1),
            (last + 1, last + 3, last + 2, last),
        ])

        mesh = bpy.data.meshes.new(name + "Mesh")
        mesh.from_pydata(vertices, [], faces)
        mesh.validate()
        mesh.update()
        obj = bpy.data.objects.new(name, mesh)
        self.collection.objects.link(obj)
        return self.register(obj, name, material, apply_rotation=False)

    def annular_frustum_segment(
            self, name, y_top, y_bottom, inner_top, outer_top,
            inner_bottom, outer_bottom, material, start_angle, end_angle,
            segments=8, bevel=0.0):
        """Build a thick armor petal that converges along the -Y axis.

        Each petal is a closed annular volume with top, bottom, inner, outer
        and end-cap surfaces. The alternating Y endpoints are used by the
        lower emitter to create a layered clamp silhouette like the reference.
        """
        if end_angle <= start_angle or segments < 1:
            raise ValueError("annular frustum requires a positive arc and segments")
        if not (0.0 < inner_top < outer_top and 0.0 < inner_bottom < outer_bottom):
            raise ValueError("annular frustum radii must be positive and ordered")

        vertices = []
        faces = []
        for index in range(segments + 1):
            angle = start_angle + (end_angle - start_angle) * index / segments
            c = math.cos(angle)
            s = math.sin(angle)
            vertices.extend([
                (c * inner_top, y_top, s * inner_top),
                (c * outer_top, y_top, s * outer_top),
                (c * inner_bottom, y_bottom, s * inner_bottom),
                (c * outer_bottom, y_bottom, s * outer_bottom),
            ])

        for index in range(segments):
            current = index * 4
            following = (index + 1) * 4
            faces.extend([
                (current, current + 1, following + 1, following),
                (current + 2, following + 2, following + 3, current + 3),
                (current, following, following + 2, current + 2),
                (current + 1, current + 3, following + 3, following + 1),
            ])

        last = segments * 4
        faces.extend([
            (0, 2, 3, 1),
            (last, last + 1, last + 3, last + 2),
        ])

        mesh = bpy.data.meshes.new(name + "Mesh")
        mesh.from_pydata(vertices, [], faces)
        mesh.validate()
        mesh.update()
        obj = bpy.data.objects.new(name, mesh)
        self.collection.objects.link(obj)
        return self.register(obj, name, material, bevel=bevel,
                             apply_rotation=False)

    def segmented_annulus(self, name, y, inner, outer, height, materials,
                          sectors=16, group_size=1, gap_degrees=1.2,
                          segments=160):
        step = math.tau / sectors
        gap = math.radians(gap_degrees)
        for index in range(sectors):
            start = index * step + gap * 0.5
            end = (index + 1) * step - gap * 0.5
            material = materials[(index // group_size) % len(materials)]
            self.annulus_arc(
                "%s-%02d" % (name, index), y, inner, outer, height, material,
                start, end, max(2, round(segments / sectors)),
            )

    def torus_y(self, name, y, major_radius, minor_radius, material,
                major_segments=96, minor_segments=8):
        bpy.ops.mesh.primitive_torus_add(
            major_radius=major_radius,
            minor_radius=minor_radius,
            major_segments=major_segments,
            minor_segments=minor_segments,
            location=(0.0, y, 0.0),
            rotation=(math.pi * 0.5, 0.0, 0.0),
        )
        return self.register(bpy.context.object, name, material, smooth=True)

    def oriented_box(self, name, angle, distance, y, length, height, width,
                     material, tangent_offset=0.0, bevel=0.0, smooth=False):
        direction = Vector((math.cos(angle), 0.0, math.sin(angle)))
        tangent = Vector((-math.sin(angle), 0.0, math.cos(angle)))
        location = direction * distance + tangent * tangent_offset
        location.y = y
        return self.box(
            name, location, (length, height, width), material,
            rotation=(0.0, -angle, 0.0), bevel=bevel, smooth=smooth,
        )

    def radial_box(self, name, angle, radius, y, radial_length, height,
                   tangent_width, material, bevel=0.0):
        return self.oriented_box(
            name, angle, radius, y, radial_length, height, tangent_width,
            material, bevel=bevel,
        )

    def lamp_blocks(self, name, y, hull_radius, material,
                    height=0.16, pitch=1.35, fill_ratio=0.50,
                    protrusion=0.055, count=None, phase=0.0):
        """Build a ring of separate inset rectangular lamps around a hull.

        Every lamp uses one material. The tangent gap between neighboring
        blocks is intentionally close to their width so the array never reads
        as a connected light ring. A dark mounting cup intersects the hull and
        the emissive insert intersects the cup, keeping every block attached.
        """
        circumference = math.tau * hull_radius
        if count is None:
            count = max(6, round(circumference / pitch))
        step = math.tau / count
        spacing = circumference / count
        tangent_width = spacing * fill_ratio
        housing_depth = 0.19
        lamp_depth = 0.15
        housing_radius = hull_radius - housing_depth * 0.5 + protrusion * 0.55
        lamp_radius = hull_radius - lamp_depth * 0.5 + protrusion

        for index in range(count):
            angle = phase + index * step
            self.radial_box(
                "%s-%02d-Housing" % (name, index), angle, housing_radius,
                y, housing_depth, height + 0.055, tangent_width, "Trim",
                bevel=0.006,
            )
            self.radial_box(
                "%s-%02d-Lamp" % (name, index), angle, lamp_radius,
                y, lamp_depth, height, tangent_width * 0.88, material,
                bevel=0.006,
            )
        return count

    def join(self):
        bpy.ops.object.select_all(action="DESELECT")
        for obj in self.objects:
            obj.select_set(True)
        bpy.context.view_layer.objects.active = self.objects[0]
        bpy.ops.object.join()
        result = bpy.context.object
        result.name = "RingCarrier-Assembly"
        result.data.name = "RingCarrier-AssemblyMesh"
        bpy.ops.object.origin_set(type="ORIGIN_CURSOR")
        return result


def build_arm(builder, angle, arm_index):
    mats = builder.materials
    hull_dark = "HullDark"
    hull_mid = "HullMid"
    hull_light = "HullLight"
    hull_black = "HullBlack"
    warm = "WarmWindow"
    hot = "HotWindow"
    cyan = "EngineCyan"
    top_light = "TopLight"
    ring_glow = "RingGlow"
    ring_blue = "RingBlue"

    # The arm is assembled in seven overlapping load-bearing bays. Each bay
    # physically penetrates the previous one, so no component floats free.
    start = 7.1
    bay_length = 3.35
    for bay in range(7):
        distance = start + bay * bay_length + bay_length * 0.5
        taper = bay / 6.0
        width = 4.7 - taper * 1.12
        height = 1.42 - taper * 0.28
        builder.oriented_box(
            "ARM%02d-%02d-Core" % (arm_index, bay), angle, distance, 0.34,
            bay_length + 0.18, height, width, hull_dark, bevel=0.12,
        )
        builder.oriented_box(
            "ARM%02d-%02d-TopPlate" % (arm_index, bay), angle, distance, 1.06,
            bay_length - 0.2, 0.22, width * 0.82, hull_mid, bevel=0.07,
        )
        builder.oriented_box(
            "ARM%02d-%02d-Spine" % (arm_index, bay), angle, distance, 1.31,
            bay_length - 0.42, 0.28, width * 0.24, hull_black, bevel=0.05,
        )

        # Exposed side beams create the dense mechanical silhouette visible in
        # the reference instead of a plain rectangular wing.
        for side in (-1.0, 1.0):
            builder.oriented_box(
                "ARM%02d-%02d-SideBeam%+d" % (arm_index, bay, side),
                angle, distance, 0.45, bay_length - 0.08, 0.72, 0.3,
                hull_black, tangent_offset=side * (width * 0.5 + 0.08),
                bevel=0.045,
            )
            builder.oriented_box(
                "ARM%02d-%02d-SideArmor%+d" % (arm_index, bay, side),
                angle, distance, 0.83, bay_length - 0.55, 0.24, 0.42,
                hull_light, tangent_offset=side * (width * 0.39),
                bevel=0.035,
            )
            # Broad outboard machinery pods enlarge the arm cross-section and
            # break the long tube-like silhouette seen from above.
            if bay < 6:
                builder.oriented_box(
                    "ARM%02d-%02d-OutboardPod%+d" % (arm_index, bay, side),
                    angle, distance, 0.73, bay_length * (0.74 if bay % 2 else 0.52),
                    0.58, 1.25, hull_mid if bay % 2 else hull_dark,
                    tangent_offset=side * (width * 0.55 + 0.42), bevel=0.08,
                )
                builder.oriented_box(
                    "ARM%02d-%02d-OutboardCap%+d" % (arm_index, bay, side),
                    angle, distance, 1.08, bay_length * 0.36, 0.18, 0.82,
                    hull_light, tangent_offset=side * (width * 0.55 + 0.5),
                    bevel=0.025,
                )
                if bay % 2 == 0:
                    builder.oriented_box(
                        "ARM%02d-%02d-PodLamp%+d" % (arm_index, bay, side),
                        angle, distance + bay_length * 0.18, 1.18,
                        0.42, 0.08, 0.18, top_light,
                        tangent_offset=side * (width * 0.55 + 0.72),
                    )

            # Two long segmented lamp bars sit on the exposed face of each
            # side beam. They penetrate the side armor and leave a wide dark
            # interval between the bars, so each bay has discrete rectangular
            # lighting rather than a continuous deck strip.
            arm_lamp = ring_blue if bay in (2, 5) else ring_glow
            for light_index, local in enumerate((-0.73, 0.73)):
                builder.oriented_box(
                    "ARM%02d-%02d-SideLampHousing%+d-%02d"
                    % (arm_index, bay, side, light_index),
                    angle, distance + local, 0.51,
                    1.04, 0.17, 0.068, "Trim",
                    tangent_offset=side * (width * 0.5 + 0.245),
                    bevel=0.008,
                )
                builder.oriented_box(
                    "ARM%02d-%02d-SideLamp%+d-%02d"
                    % (arm_index, bay, side, light_index),
                    angle, distance + local, 0.535,
                    0.90, 0.095, 0.040, arm_lamp,
                    tangent_offset=side * (width * 0.5 + 0.255),
                    bevel=0.006,
                )

        # Top service buildings, vents and paired cyan indicator bars.
        module_width = width * (0.36 if bay % 2 == 0 else 0.27)
        module_length = bay_length * (0.52 if bay % 2 == 0 else 0.36)
        builder.oriented_box(
            "ARM%02d-%02d-Module" % (arm_index, bay), angle,
            distance + (0.34 if bay % 2 == 0 else -0.38), 1.5,
            module_length, 0.58, module_width, hull_dark, bevel=0.08,
        )
        builder.oriented_box(
            "ARM%02d-%02d-ModuleCap" % (arm_index, bay), angle,
            distance + (0.34 if bay % 2 == 0 else -0.38), 1.82,
            module_length * 0.74, 0.16, module_width * 0.58, hull_light,
            bevel=0.025,
        )
        for side in (-1.0, 1.0):
            builder.oriented_box(
                "ARM%02d-%02d-TopRail%+d" % (arm_index, bay, side), angle,
                distance, 1.15, bay_length * 0.75, 0.14, 0.1, top_light,
                tangent_offset=side * width * 0.29,
            )
            builder.oriented_box(
                "ARM%02d-%02d-TopLampHousing%+d" % (arm_index, bay, side),
                angle, distance, 1.165, bay_length * 0.50, 0.060, 0.18,
                "Trim", tangent_offset=side * width * 0.20, bevel=0.006,
            )
            builder.oriented_box(
                "ARM%02d-%02d-TopLamp%+d" % (arm_index, bay, side),
                angle, distance, 1.193, bay_length * 0.42, 0.044, 0.105,
                ring_blue if bay in (2, 5) else ring_glow,
                tangent_offset=side * width * 0.20, bevel=0.005,
            )

        # Under-arm keel, transverse braces and paired support rails.
        builder.oriented_box(
            "ARM%02d-%02d-Keel" % (arm_index, bay), angle, distance, -0.55,
            bay_length + 0.12, 0.42, width * 0.28, hull_black, bevel=0.04,
        )
        for brace in (-0.28, 0.28):
            builder.oriented_box(
                "ARM%02d-%02d-CrossBrace%+d" % (arm_index, bay, brace),
                angle, distance + bay_length * brace, -0.82,
                0.22, 0.3, width * 0.91, hull_dark, bevel=0.025,
            )
        for side in (-1.0, 1.0):
            builder.oriented_box(
                "ARM%02d-%02d-UnderRail%+d" % (arm_index, bay, side),
                angle, distance, -0.77, bay_length + 0.2, 0.18, 0.2,
                hull_mid, tangent_offset=side * width * 0.34, bevel=0.02,
            )

    # Aft docking/cargo cradle, connected into the innermost bay.
    builder.oriented_box(
        "ARM%02d-InnerCradle" % arm_index, angle, 7.4, 0.1,
        2.1, 1.5, 4.8, hull_mid, bevel=0.14,
    )
    builder.oriented_box(
        "ARM%02d-CradleRoof" % arm_index, angle, 7.2, 1.0,
        2.6, 0.34, 5.4, hull_light, bevel=0.08,
    )
    for side in (-1.0, 1.0):
        builder.oriented_box(
            "ARM%02d-CradleRail%+d" % (arm_index, side), angle, 7.0,
            0.5, 3.8, 0.52, 0.45, hull_black,
            tangent_offset=side * 2.4, bevel=0.05,
        )

    # Tapered tip with layered armor, cargo door and navigation lanterns.
    tip = 30.1
    builder.oriented_box(
        "ARM%02d-TipCore" % arm_index, angle, tip, 0.1,
        1.9, 1.35, 2.45, hull_dark, bevel=0.12,
    )
    builder.oriented_box(
        "ARM%02d-TipCap" % arm_index, angle, tip + 0.7, 0.68,
        1.05, 0.3, 2.8, hull_light, bevel=0.06,
    )
    builder.oriented_box(
        "ARM%02d-TipDoor" % arm_index, angle, tip + 0.98, 0.05,
        0.18, 0.74, 1.35, hull_black, bevel=0.04,
    )
    builder.oriented_box(
        "ARM%02d-TipDoorLight" % arm_index, angle, tip + 1.085, 0.05,
        0.055, 0.24, 1.0, warm, bevel=0.01,
    )
    for side in (-1.0, 1.0):
        builder.oriented_box(
            "ARM%02d-TipSideLight%+d" % (arm_index, side), angle, tip,
            0.54, 0.52, 0.13, 0.055, cyan,
            tangent_offset=side * 1.17, bevel=0.01,
        )

    # Small masts are tied into the tip's upper shell with visible housings.
    for side in (-1.0, 1.0):
        builder.oriented_box(
            "ARM%02d-AntennaBase%+d" % (arm_index, side), angle, tip - 0.25,
            0.78, 0.46, 0.34, 0.38, hull_mid,
            tangent_offset=side * 0.75, bevel=0.04,
        )
        tangent = Vector((-math.sin(angle), 0.0, math.cos(angle)))
        direction = Vector((math.cos(angle), 0.0, math.sin(angle)))
        base = direction * (tip - 0.25) + tangent * side * 0.75
        base.y = 0.62
        top = base + Vector((0.0, 1.4, 0.0))
        builder.cylinder_between(
            "ARM%02d-Antenna%+d" % (arm_index, side), base, top,
            0.08, hull_light, segments=8, smooth=True,
        )
        builder.cylinder(
            "ARM%02d-AntennaLamp%+d" % (arm_index, side),
            (top.x, top.y + 0.04, top.z), 0.09, 0.12, top_light,
            segments=12, rotation=(math.pi * 0.5, 0.0, 0.0),
        )


def build_ring_carrier():
    progress("Clearing scene")
    clear_scene()
    scene = bpy.context.scene
    scene.render.engine = "BLENDER_EEVEE"
    scene.render.resolution_x = 1100
    scene.render.resolution_y = 1100
    scene.render.resolution_percentage = 100
    scene.render.image_settings.file_format = "PNG"
    scene.render.film_transparent = False
    scene.world.color = (0.0015, 0.0018, 0.003)
    try:
        scene.view_settings.look = "AgX - Medium High Contrast"
    except (TypeError, ValueError):
        pass

    model_collection = bpy.data.collections.new("RING_CARRIER")
    scene.collection.children.link(model_collection)
    mats = make_materials()
    builder = Builder(model_collection, mats)
    progress("Materials ready")

    dark = "HullDark"
    mid = "HullMid"
    light = "HullLight"
    black = "HullBlack"
    blue = "HullBlue"
    trim = "Trim"
    gold = "Gold"
    ceramic = "Ceramic"
    copper = "Copper"
    deep_blue = "DeepBlue"
    warm = "WarmWindow"
    hot = "HotWindow"
    top_light = "TopLight"
    ring_glow = "RingGlow"
    ring_blue = "RingBlue"
    cyan = "EngineCyan"
    core = "EngineCore"
    plasma = "PlasmaBlue"

    # Central load-bearing drum and its broad observation terrace.
    progress("Building core")
    builder.cylinder_y("Core-LowerArmor", -2.65, 5.65, 1.45, dark, 64, bevel=0.08)
    builder.cylinder_y("Core-LowerTrim", -1.82, 5.95, 0.24, trim, 64, smooth=False)
    builder.cylinder_y("Core-CrewRing", -0.75, 4.85, 1.85, mid, 64, bevel=0.06)
    builder.cylinder_y("Core-CrewLower", -1.53, 5.35, 0.22, light, 64, smooth=False)
    builder.cylinder_y("Core-CrewUpper", 0.18, 5.18, 0.28, ceramic, 64, smooth=False)
    builder.cylinder_y("Core-Waist", 1.35, 4.08, 1.8, dark, 64, bevel=0.05)
    builder.cylinder_y("Core-TowerBase", 2.45, 3.6, 0.8, mid, 64, bevel=0.05)
    builder.cylinder_y("Core-Tower", 4.45, 3.0, 3.4, dark, 64, bevel=0.04)
    builder.cylinder_y("Core-TowerCollar", 5.72, 3.42, 0.45, light, 64, bevel=0.04)
    builder.cylinder_y("Core-CommandDrum", 7.25, 2.55, 2.4, mid, 64, bevel=0.05)
    builder.cylinder_y("Core-CommandCap", 8.55, 2.05, 0.32, ceramic, 64, bevel=0.04)
    progress("Core complete")

    # Exactly thirteen primary circumferential courses span the command tower,
    # crown, core and main ring. They alternate white/blue from top to bottom,
    # so the ship keeps a readable three-layer rhythm without glowing on every
    # deck. Arm-mounted rectangular strips are separate and not counted here.
    circumferential_bands = (
        ("Command-Top", 9.16, 2.31, ring_glow, 0.12, 1.20),
        ("Command-Upper", 8.46, 2.95, ring_blue, 0.13, 1.25),
        ("Command-Lower", 7.76, 3.61, ring_glow, 0.14, 1.30),
        ("Command-Base", 7.18, 4.34, ring_blue, 0.15, 1.30),
        ("Crown", 5.66, 7.14, ring_glow, 0.16, 1.30),
        ("Tower-Upper", 5.22, 3.00, ring_blue, 0.13, 1.25),
        ("Tower-MidUpper", 4.30, 3.00, ring_glow, 0.13, 1.25),
        ("Tower-MidLower", 3.55, 3.00, ring_blue, 0.13, 1.25),
        ("Tower-Lower", 2.91, 3.00, ring_glow, 0.13, 1.25),
        ("Core-Upper", 1.95, 4.08, ring_blue, 0.15, 1.30),
        ("Core-Waist", 0.73, 4.08, ring_glow, 0.15, 1.30),
        ("Observation", -0.76, 4.85, ring_blue, 0.16, 1.30),
        ("MainRing", -1.82, 10.12, ring_glow, 0.18, 1.35),
    )
    for index, (label, y, radius, material, height, pitch) in enumerate(
        circumferential_bands
    ):
        builder.lamp_blocks(
            "PrimaryLampBlock-%02d-%s" % (index, label),
            y, radius, material, height=height, pitch=pitch,
            protrusion=0.050 if radius < 3.5 else 0.055,
        )
    progress("Core segmented lamp blocks complete")

    # Main lower ring: heavy annular armor, trim bands, radial ribbing and
    # segmented surface modules.
    progress("Building main ring")
    builder.annulus("MainRing-Base", -1.82, 6.35, 9.8, 1.55, dark, 128)
    builder.annulus("MainRing-TopArmor", -0.91, 6.42, 9.52, 0.34, mid, 128)
    builder.annulus("MainRing-OuterBand", -1.82, 9.45, 10.12, 0.42, light, 128)
    builder.annulus("MainRing-UnderArmor", -2.61, 6.72, 9.46, 0.34, black, 128)
    for index in range(64):
        angle = index * math.tau / 64.0
        builder.radial_box(
            "MainRing-Rib-%03d" % index, angle, 8.18, -0.66,
            1.28, 0.38, 0.48,
            gold if index % 8 == 0 else (light if index % 3 == 0 else mid),
            bevel=0.035,
        )
        builder.radial_box(
            "MainRing-Support-%03d" % index, angle, 8.39, -2.47,
            1.08, 0.28, 0.44, dark, bevel=0.025,
        )
    progress("Main ring lamp blocks complete")

    # Sixteen radial spokes tie the center into the lower ring.
    for index in range(16):
        angle = index * math.tau / 16.0 + math.tau / 32.0
        builder.oriented_box(
            "MainRing-Spoke-%02d" % index, angle, 5.05, -2.15,
            3.2, 0.55, 0.58, black, bevel=0.04,
        )
        builder.oriented_box(
            "MainRing-SpokeTop-%02d" % index, angle, 5.0, -1.78,
            2.85, 0.18, 0.32, mid, bevel=0.02,
        )
        builder.radial_box(
            "MainRing-SpokeLight-%02d" % index, angle, 5.65, -1.65,
            0.12, 0.24, 0.2, warm, bevel=0.012,
        )

    # Four close-in docking horseshoes and armored arm roots.
    progress("Building arms")
    for arm_index, angle in enumerate((0.0, math.pi * 0.5, math.pi, math.pi * 1.5)):
        builder.radial_box(
            "ArmRoot-%d" % arm_index, angle, 8.35, 0.82,
            3.15, 2.75, 5.4, mid, bevel=0.18,
        )
        builder.radial_box(
            "ArmRootTop-%d" % arm_index, angle, 8.1, 2.18,
            2.0, 0.34, 6.3, light, bevel=0.09,
        )
        builder.radial_box(
            "ArmRootCollar-%d" % arm_index, angle, 9.55, 0.82,
            0.62, 2.15, 4.9, black, bevel=0.08,
        )
        for side in (-1.0, 1.0):
            builder.oriented_box(
                "ArmRootTruss-%d-%+d" % (arm_index, side), angle, 7.4,
                0.25, 2.4, 0.42, 0.5, black,
                tangent_offset=side * 2.2, bevel=0.04,
            )
        build_arm(builder, angle, arm_index)
    progress("Arms complete")

    # Crown ring and its radial buttresses.
    progress("Building crown")
    builder.annulus("Crown-Base", 5.18, 5.05, 7.35, 0.72, dark, 112)
    builder.annulus("Crown-TopPlate", 5.66, 4.92, 7.14, 0.26, mid, 112)
    builder.annulus("Crown-OuterBand", 5.28, 7.08, 7.66, 0.36, light, 112)
    for index in range(40):
        angle = index * math.tau / 40.0
        builder.radial_box(
            "Crown-Segment-%02d" % index, angle, 6.26, 5.73,
            1.0, 0.3, 0.42,
            light if index % 4 == 0 else (mid if index % 2 else dark),
            bevel=0.028,
        )
    for index in range(12):
        angle = index * math.tau / 12.0
        builder.oriented_box(
            "Crown-Buttress-%02d" % index, angle, 4.4, 4.85,
            3.0, 0.56, 0.4, black, bevel=0.04,
        )
        builder.radial_box(
            "Crown-ButtressLight-%02d" % index, angle, 4.7, 5.18,
            1.1, 0.1, 0.12, warm,
        )
    progress("Crown complete")

    # Eight connected crown towers with layered caps and beacons.
    for index in range(8):
        angle = index * math.tau / 8.0 + math.tau / 16.0
        direction = Vector((math.cos(angle), 0.0, math.sin(angle)))
        base = direction * 6.05
        builder.oriented_box(
            "Crown-Tower-%02d-Base" % index, angle, 6.05, 6.0,
            1.15, 0.9, 1.05, mid, bevel=0.06,
        )
        builder.oriented_box(
            "Crown-Tower-%02d-Cap" % index, angle, 6.05, 6.55,
            0.65, 0.32, 0.66, ceramic, bevel=0.04,
        )
        builder.oriented_box(
            "Crown-Tower-%02d-Window" % index, angle, 6.65, 6.02,
            0.07, 0.22, 0.46, hot,
        )
        top = base + Vector((0.0, 7.32, 0.0))
        builder.cylinder_between(
            "Crown-Tower-%02d-Mast" % index, base + Vector((0.0, 6.45, 0.0)),
            top, 0.055, light, segments=8,
        )
        builder.cylinder(
            "Crown-Tower-%02d-Beacon" % index,
            (top.x, top.y + 0.10, top.z), 0.13, 0.18, ring_glow,
            segments=16, rotation=(math.pi * 0.5, 0.0, 0.0),
        )

    # Command pagoda. Stepped tiers keep the silhouette close to the reference
    # while leaving clear observation decks between the rings.
    builder.cylinder_y("Command-Tier1", 6.92, 4.35, 0.55, dark, 64, bevel=0.05)
    builder.cylinder_y("Command-Tier2", 7.48, 3.62, 0.58, mid, 64, bevel=0.05)
    builder.cylinder_y("Command-Tier3", 8.12, 2.95, 0.68, dark, 64, bevel=0.04)
    builder.cylinder_y("Command-Tier4", 8.82, 2.3, 0.74, mid, 48, bevel=0.04)
    builder.cylinder_y("Command-Roof", 9.35, 2.55, 0.22, ceramic, 48, bevel=0.03)
    builder.cylinder_y("Command-Cupola", 9.72, 1.25, 0.72, dark, 40, bevel=0.03)
    builder.cylinder_y("Command-Mast", 10.7, 0.16, 1.8, light, 12, smooth=True)

    # Top mast and a compact beacon. Its small footprint keeps the stepped
    # command decks readable instead of creating a large overexposed cap.
    builder.cylinder_y("TopMast-Thick", 10.15, 0.38, 1.25, dark, 16, bevel=0.025)
    builder.cylinder_y("TopMast-Thin", 11.1, 0.1, 1.7, light, 12, smooth=True)
    builder.cylinder_y(
        "TopMast-Beacon", 11.98, 0.12, 0.18, ring_glow, segments=16,
    )

    # Lower emitter assembly. The reference reads as a heavy mechanical
    # shutter: a broad mounting shoulder, three converging housings and a
    # crown of overlapping armor petals. Every layer penetrates the previous
    # one, so the visible taper remains structurally attached to the keel.
    # This is intentionally an emitter assembly only; no beam geometry is
    # generated on starship 2.
    builder.annulus("Emitter-ShoulderBase", -3.30, 3.52, 5.34, 1.18, dark, 96)
    builder.annulus("Emitter-ShoulderStep", -3.08, 4.04, 5.28, 0.32, mid, 96)
    builder.annulus("Emitter-ShoulderLip", -3.72, 4.12, 5.05, 0.30, light, 96)
    builder.annulus("Emitter-ShoulderRecess", -4.01, 3.90, 4.74, 0.24, black, 96)
    builder.cylinder_y("Emitter-MountCollar", -3.82, 4.22, 0.86, mid, 96,
                       bevel=0.055, radius_top=3.74)
    builder.cylinder_y("Emitter-BodyUpper", -4.78, 3.76, 1.46, dark, 72,
                       bevel=0.045, radius_top=3.15)
    builder.cylinder_y("Emitter-BodyLower", -6.16, 3.16, 1.72, mid, 64,
                       bevel=0.04, radius_top=2.25)
    builder.cylinder_y("Emitter-Barrel", -7.34, 2.23, 1.08, black, 56,
                       bevel=0.03, radius_top=1.58)
    builder.cylinder_y("Emitter-NozzleHousing", -7.94, 1.62, 0.48, dark, 48,
                       bevel=0.03, radius_top=1.22)
    builder.cylinder_y("Emitter-Throat", -8.18, 1.20, 0.24, black, 48,
                       bevel=0.02, radius_top=0.94)

    # Non-emissive structural ribs preserve the stepped, manufactured
    # silhouette. They are metal collars, not additional lamp courses.
    builder.annulus("Emitter-RingUpper", -4.45, 2.78, 3.82, 0.28, light, 72)
    builder.annulus("Emitter-RingMid", -5.48, 2.05, 3.22, 0.32, light, 64)
    builder.annulus("Emitter-RingLower", -6.68, 1.40, 2.55, 0.28, light, 56)
    builder.annulus("Emitter-RingTip", -7.62, 0.92, 1.82, 0.24, light, 48)

    # Twelve broad clamp petals alternate between long and short tips. The
    # dark structural body carries a narrower silver face plate, giving the
    # tips the layered armor weight visible in the reference close-up.
    petal_count = 12
    petal_step = math.tau / petal_count
    petal_gap = math.radians(3.25)
    for index in range(petal_count):
        angle = index * petal_step
        half_arc = petal_step * 0.5 - petal_gap * 0.5
        long_petal = index % 2 == 0
        y_bottom = -8.16 if long_petal else -7.68
        outer_bottom = 2.76 if long_petal else 2.94
        inner_bottom = 1.64 if long_petal else 1.88
        builder.annular_frustum_segment(
            "Emitter-Petal-%02d" % index,
            -3.64, y_bottom, 3.38, 5.03, inner_bottom, outer_bottom,
            mid if long_petal else dark,
            angle - half_arc, angle + half_arc, segments=5, bevel=0.035,
        )
        face_inner_bottom = outer_bottom - 0.66
        face_outer_bottom = outer_bottom + 0.12
        builder.annular_frustum_segment(
            "Emitter-PetalFace-%02d" % index,
            -3.82, y_bottom + 0.24,
            3.98, 5.15, face_inner_bottom, face_outer_bottom,
            light if index % 3 == 0 else trim,
            angle - half_arc * 0.68, angle + half_arc * 0.68,
            segments=4, bevel=0.025,
        )

        # Hinge blocks bridge each petal into the shoulder and remain visible
        # outside the cone above it.
        builder.radial_box(
            "Emitter-PetalHinge-%02d" % index, angle, 4.63, -3.58,
            1.06, 0.62, 1.18, dark if index % 2 else mid, bevel=0.035,
        )
        builder.radial_box(
            "Emitter-PetalHingeCap-%02d" % index, angle, 4.76, -3.48,
            0.74, 0.22, 0.72, light, bevel=0.018,
        )

        # A narrow longitudinal rib is embedded along the outer face of each
        # petal, reinforcing the long mechanical lines toward the aperture.
        direction = Vector((math.cos(angle), 0.0, math.sin(angle)))
        outer_top = 4.88
        outer_tip = outer_bottom + 0.13
        start = direction * outer_top
        start.y = -3.92
        end = direction * outer_tip
        end.y = y_bottom + 0.20
        builder.cylinder_between(
            "Emitter-PetalSpine-%02d" % index,
            start, end, 0.095, light if long_petal else trim,
            segments=8, smooth=True,
        )

    # Recessed aperture face. It is a static white core with a cool blue inner
    # collar and a dark focusing throat, not a laser beam.
    builder.annulus("Emitter-CavityRim", -8.28, 0.78, 1.28, 0.26, light, 64)
    builder.annulus("Emitter-CavityShade", -8.37, 0.40, 1.06, 0.18, black, 64)
    builder.annulus("Emitter-InnerGlow", -8.43, 0.31, 0.72, 0.12, cyan, 64)
    builder.cylinder_y("Emitter-Core", -8.47, 0.34, 0.07, core, 48, smooth=False)

    # Insets and paired clamp bolts break up the shoulder without creating
    # detached decoration.
    for index in range(24):
        angle = index * math.tau / 24.0
        builder.radial_box(
            "Emitter-ShoulderPanel-%02d" % index, angle, 5.23, -3.30,
            0.24, 0.68, 0.78, black if index % 3 else deep_blue,
            bevel=0.015,
        )
        builder.cylinder(
            "Emitter-ShoulderBolt-%02d" % index,
            (math.cos(angle) * 4.94, -3.05, math.sin(angle) * 4.94),
            0.09, 0.10, light, segments=10,
            rotation=(math.pi * 0.5, 0.0, 0.0), bevel=0.006,
        )
    progress("Emitter complete")

    # Four large downward floodlights embedded beneath the lower ring.
    for index in range(16):
        angle = index * math.tau / 16.0 + math.tau / 32.0
        direction = Vector((math.cos(angle), 0.0, math.sin(angle)))
        location = direction * 7.76
        builder.cylinder_y(
            "UnderFlood-Housing-%02d" % index, -2.84, 0.34, 0.34,
            black, 16, bevel=0.02,
        )
        obj = builder.objects[-1]
        obj.location.x = location.x
        obj.location.z = location.z
        builder.cylinder_y(
            "UnderFlood-Lens-%02d" % index, -3.03, 0.24, 0.1,
            hot if index % 4 == 0 else warm, 16,
        )
        obj = builder.objects[-1]
        obj.location.x = location.x
        obj.location.z = location.z

    # Cardinal navigation lights and four long docking approach beacons.
    for index in range(4):
        angle = index * math.tau / 4.0
        builder.radial_box(
            "Nav-Lamp-%d" % index, angle, 10.18, -1.8,
            0.2, 0.44, 0.38, cyan, bevel=0.015,
        )
        builder.radial_box(
            "Nav-LampInner-%d" % index, angle, 9.98, -1.8,
            0.3, 0.55, 0.55, black, bevel=0.02,
        )

    # Small inset service panels break up the largest surfaces and reinforce
    # the dense, slightly industrial reference silhouette.
    for index in range(48):
        angle = (index + 0.5) * math.tau / 48.0
        builder.radial_box(
            "MainRing-Panel-%02d" % index, angle, 7.75, -0.76,
            1.4, 0.16, 0.38,
            deep_blue if index % 4 == 0 else trim,
            bevel=0.012,
        )
        if index % 2 == 0:
            builder.radial_box(
                "MainRing-PanelLight-%02d" % index, angle, 7.93, -0.69,
                0.45, 0.12, 0.14, top_light,
            )

    progress("Joining %d model objects" % len(builder.objects))
    ship = builder.join()
    progress("Join complete")
    ship.show_name = False

    # Preview-only collection. Its camera and lights are never exported.
    preview = bpy.data.collections.new("PREVIEW")
    scene.collection.children.link(preview)

    camera_data = bpy.data.cameras.new("PreviewCamera")
    camera = bpy.data.objects.new("PreviewCamera", camera_data)
    preview.objects.link(camera)
    camera.location = (63.0, 51.0, 72.0)
    target = Vector((0.0, -0.5, 0.0))
    camera.rotation_euler = (target - camera.location).to_track_quat("-Z", "Y").to_euler()
    camera_data.lens = 58.0
    scene.camera = camera

    key_data = bpy.data.lights.new("Key", "AREA")
    key_data.energy = 3600.0
    key_data.shape = "DISK"
    key_data.size = 18.0
    key_data.color = (0.82, 0.9, 1.0)
    key = bpy.data.objects.new("Key", key_data)
    preview.objects.link(key)
    key.location = (-26.0, 38.0, 26.0)
    key.rotation_euler = (Vector((0.0, 0.0, 0.0)) - key.location).to_track_quat("-Z", "Y").to_euler()

    fill_data = bpy.data.lights.new("Fill", "AREA")
    fill_data.energy = 1750.0
    fill_data.size = 22.0
    fill_data.color = (1.0, 0.84, 0.68)
    fill = bpy.data.objects.new("Fill", fill_data)
    preview.objects.link(fill)
    fill.location = (32.0, -12.0, 24.0)
    fill.rotation_euler = (Vector((0.0, -1.0, 0.0)) - fill.location).to_track_quat("-Z", "Y").to_euler()

    rim_data = bpy.data.lights.new("Rim", "AREA")
    rim_data.energy = 4200.0
    rim_data.size = 14.0
    rim_data.color = (0.42, 0.67, 1.0)
    rim = bpy.data.objects.new("Rim", rim_data)
    preview.objects.link(rim)
    rim.location = (12.0, 12.0, -35.0)
    rim.rotation_euler = (Vector((0.0, 0.0, 0.0)) - rim.location).to_track_quat("-Z", "Y").to_euler()

    progress("Saving %s" % BLEND_PATH)
    bpy.ops.wm.save_as_mainfile(filepath=str(BLEND_PATH))
    progress("Saved %s" % BLEND_PATH)

    PREVIEW_PATH.parent.mkdir(parents=True, exist_ok=True)
    scene.render.filepath = str(PREVIEW_PATH)
    progress("Rendering %s" % PREVIEW_PATH)
    bpy.ops.render.render(write_still=True)
    progress("Rendered %s" % PREVIEW_PATH)


if __name__ == "__main__":
    build_ring_carrier()
