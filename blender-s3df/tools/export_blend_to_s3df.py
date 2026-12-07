"""
Export Blender collections to the standalone S3DF model format.

This script only reads .blend files. It does not rebuild their scenes or save
over the source files, so models edited by hand in Blender are preserved.

Run this script with the host project as the working directory. With no model
file argument, every top-level .blend file in ./blender is scanned and each
exported model is written to ./assets/models. One .blend normally corresponds
to one same-named .s3df:

    blender --background --python-exit-code 1 \
        --python blender-s3df/tools/export_blend_to_s3df.py

To convert one model:

    blender --background --python-exit-code 1 \
        --python blender-s3df/tools/export_blend_to_s3df.py -- \
        blender/dreadnought.blend

A .blend containing exactly one exportable mesh collection is unambiguous. If
it contains several collections, its file name must match one collection (for
example dreadnought.blend selects DREADNOUGHT), or --collection can be used.
PREVIEW-style collections containing only cameras and lights are ignored.
Model axes must use the game convention:

    +X = right, +Y = up, +Z = forward

Useful options:

    --collection DREADNOUGHT
        Export only this collection (the argument may be repeated).

    --output assets/models
        Change the output directory. If this ends in .s3df and exactly one
        model is selected, it is used as the output file.

    --origin-mode object|bounds|world
        Select how model-space zero is chosen. "object" uses the only mesh
        object's origin; "bounds" uses the collection bounds center; "world"
        uses world-space zero.

    --origin "RING_CARRIER=68,0,0"
        Override the origin for one collection. May be repeated.

    --list-collections
        List exportable top-level collections without writing files.

    --include-hidden
        Include objects disabled for rendering.

The output format is version 1 S3DF: a 16-byte little-endian header followed by
ten floats per vertex (position XYZ, normal XYZ, color RGBA).
"""

import argparse
import math
import os
import re
import struct
import sys
import tempfile
from pathlib import Path

import bpy
from mathutils import Vector


MAGIC = b"S3DF"
VERSION = 1
FLOATS_PER_VERTEX = 10
HEADER = struct.Struct("<4sIIf")
VERTEX = struct.Struct("<10f")

HOST_PROJECT = Path.cwd()
MODEL_DIR = HOST_PROJECT / "blender"
DEFAULT_OUTPUT = HOST_PROJECT / "assets" / "models"

# Unknown materials use their Blender diffuse/Principled color instead.
GAME_COLORS = {
    "HullBlack": "080a0d",
    "HullDark": "1b2026",
    "HullMid": "41484f",
    "HullLight": "a6abb0",
    "HullBlue": "38444d",
    "Trim": "0d1014",
    "Gold": "d9dee3",
    "WarmWindow": "f8faff",
    "HotWindow": "ffffff",
    "TopLight": "8793a3",
    "EngineCyan": "62c9ff",
    "EngineCore": "efffff",
    "PlasmaBlue": "79d8ff",
    "Ceramic": "c9ced0",
    "Copper": "c4cbd1",
    "DeepBlue": "22384d",
    "CargoOrange": "ffffff",
    "RingGlow": "edf8ff",
    "RingBlue": "32b8ff",
}

# S3DF alpha is normally 1.0 for opaque geometry. Dedicated lamp-band
# materials use it as a stable gameplay material tag; BlenderModelShader still
# renders every mesh opaque. This avoids fragile RGB-threshold lamp detection.
MATERIAL_ALPHA_TAGS = {
    "RingGlow": 0.22,
    "RingBlue": 0.42,
}


def script_arguments():
    if "--" not in sys.argv:
        return []
    return sys.argv[sys.argv.index("--") + 1:]


def parse_origin(value):
    parts = value.split(",")
    if len(parts) != 3:
        raise argparse.ArgumentTypeError("origin must contain three numbers: X,Y,Z")
    try:
        return tuple(float(part.strip()) for part in parts)
    except ValueError as error:
        raise argparse.ArgumentTypeError("origin must contain three numbers: X,Y,Z") from error


def parse_origin_override(value):
    if "=" not in value:
        raise argparse.ArgumentTypeError("origin override must use COLLECTION=X,Y,Z")
    name, coordinates = value.split("=", 1)
    name = name.strip()
    if not name:
        raise argparse.ArgumentTypeError("collection name before '=' cannot be empty")
    return name, parse_origin(coordinates)


def parse_args():
    parser = argparse.ArgumentParser(
        description="Export model .blend files to S3DF models.",
    )
    parser.add_argument(
        "--blend",
        type=Path,
        action="append",
        default=[],
        help="Model blend file. Repeat as needed. Defaults to all blender/*.blend files.",
    )
    parser.add_argument(
        "--output",
        type=Path,
        default=DEFAULT_OUTPUT,
        help="Output directory (default: assets/models).",
    )
    parser.add_argument(
        "--collection",
        action="append",
        default=[],
        help="Choose a collection when a blend contains several models.",
    )
    parser.add_argument(
        "--origin-mode",
        choices=("object", "bounds", "world"),
        default=None,
        help="Automatic origin mode. Defaults to 'object' for one mesh, otherwise 'bounds'.",
    )
    parser.add_argument(
        "--origin",
        action="append",
        default=[],
        type=parse_origin_override,
        help="Per-collection origin using COLLECTION=X,Y,Z. Repeat as needed.",
    )
    parser.add_argument(
        "--include-hidden",
        action="store_true",
        help="Include hidden and render-disabled mesh objects.",
    )
    parser.add_argument(
        "--list-collections",
        action="store_true",
        help="List exportable collections without writing files.",
    )
    parser.add_argument(
        "blends",
        nargs="*",
        type=Path,
        help="Model blend files. With no files, scan blender/*.blend.",
    )
    return parser.parse_args(script_arguments())


def resolve_blend_paths(args):
    requested = list(args.blend) + list(args.blends)
    if not requested:
        requested = sorted(MODEL_DIR.glob("*.blend"))
        if not requested:
            raise ValueError(
                "no model .blend files found in %s" % MODEL_DIR
            )

    paths = []
    seen = set()
    for path in requested:
        if not path.is_absolute():
            path = (Path.cwd() / path).resolve()
        else:
            path = path.resolve()
        if path not in seen:
            seen.add(path)
            paths.append(path)
    return paths


def load_blend(path):
    if not path.is_file():
        raise FileNotFoundError("Blend file not found: %s" % path)
    if bpy.data.filepath:
        current = Path(bpy.data.filepath).resolve()
        if current == path:
            return path
    bpy.ops.wm.open_mainfile(filepath=str(path))
    return path


def collection_meshes(collection, include_hidden):
    meshes = []
    seen = set()

    def visit(current):
        if not include_hidden and (current.hide_render or current.hide_viewport):
            return
        for obj in current.objects:
            if obj.name in seen or obj.type != "MESH":
                continue
            if len(obj.data.vertices) == 0:
                continue
            if not include_hidden and (obj.hide_render or obj.hide_viewport):
                continue
            seen.add(obj.name)
            meshes.append(obj)
        for child in current.children:
            visit(child)

    visit(collection)
    return meshes


def top_level_models(include_hidden):
    models = []
    for collection in bpy.context.scene.collection.children:
        meshes = collection_meshes(collection, include_hidden)
        if meshes:
            models.append((collection, meshes))
    return models


def requested_models(names, include_hidden):
    if not names:
        return top_level_models(include_hidden)

    models = []
    missing = []
    for name in names:
        collection = bpy.data.collections.get(name)
        if collection is None:
            missing.append(name)
            continue
        meshes = collection_meshes(collection, include_hidden)
        if not meshes:
            print("Skipping '%s': it contains no exportable mesh objects." % name)
            continue
        models.append((collection, meshes))

    if missing:
        raise ValueError("Collection(s) not found: %s" % ", ".join(missing))
    return models


def normalized_model_name(value):
    value = re.sub(r"[^A-Za-z0-9]+", "-", value).strip("-").lower()
    return value or "model"


def automatic_models(blend_path, names, include_hidden):
    if names:
        return requested_models(names, include_hidden)

    models = top_level_models(include_hidden)
    if len(models) == 1:
        return models

    blend_name = normalized_model_name(blend_path.stem)
    matching = [
        model for model in models
        if normalized_model_name(model[0].name) == blend_name
    ]
    if len(matching) == 1:
        return matching
    if not models:
        return []

    choices = ", ".join(collection.name for collection, _ in models)
    raise ValueError(
        "'%s' contains %d model collections (%s). Rename the file to match one "
        "collection, split it into one .blend per model, or pass --collection."
        % (blend_path.name, len(models), choices)
    )


def srgb_hex(value):
    value = value.lstrip("#")
    return tuple(int(value[index:index + 2], 16) / 255.0 for index in (0, 2, 4))


def linear_to_srgb(value):
    if value <= 0.0031308:
        return 12.92 * value
    return 1.055 * value ** (1.0 / 2.4) - 0.055


def material_name(material):
    if material is None:
        return "HullMid"
    return re.sub(r"\.\d{3}$", "", material.name)


def fallback_material_color(material):
    rgba = material.diffuse_color
    if material.use_nodes and material.node_tree is not None:
        principled = material.node_tree.nodes.get("Principled BSDF")
        if principled is not None and "Base Color" in principled.inputs:
            rgba = principled.inputs["Base Color"].default_value
    return tuple(max(0.0, min(1.0, linear_to_srgb(channel))) for channel in rgba[:3])


def material_color(material):
    name = material_name(material)
    value = GAME_COLORS.get(name)
    if value is not None:
        return srgb_hex(value)
    if material is None:
        return srgb_hex(GAME_COLORS["HullMid"])
    return fallback_material_color(material)


def material_alpha(material):
    return MATERIAL_ALPHA_TAGS.get(material_name(material), 1.0)


def safe_filename(value):
    name = value.replace("_", "-")
    name = re.sub(r"[^A-Za-z0-9.-]+", "-", name)
    name = re.sub(r"-+", "-", name).strip("-.").lower()
    if not name:
        name = "model"
    return name


def output_filename(blend_path):
    return safe_filename(blend_path.stem) + ".s3df"


def collection_bounds_center(meshes):
    minimum = Vector((math.inf, math.inf, math.inf))
    maximum = Vector((-math.inf, -math.inf, -math.inf))
    found_corner = False

    for obj in meshes:
        for corner in obj.bound_box:
            point = obj.matrix_world @ Vector(corner)
            minimum.x = min(minimum.x, point.x)
            minimum.y = min(minimum.y, point.y)
            minimum.z = min(minimum.z, point.z)
            maximum.x = max(maximum.x, point.x)
            maximum.y = max(maximum.y, point.y)
            maximum.z = max(maximum.z, point.z)
            found_corner = True

    if not found_corner:
        return Vector((0.0, 0.0, 0.0))
    return (minimum + maximum) * 0.5


def automatic_origin(collection, meshes, mode):
    if mode == "world":
        return Vector((0.0, 0.0, 0.0))
    if mode == "bounds":
        return collection_bounds_center(meshes)
    if len(meshes) == 1:
        return meshes[0].matrix_world.translation.copy()
    return collection_bounds_center(meshes)


def export_collection(collection, meshes, output_path, origin):
    depsgraph = bpy.context.evaluated_depsgraph_get()
    radius = 0.0
    triangle_count = 0
    source_vertex_count = 0
    vertex_count = 0

    output_path.parent.mkdir(parents=True, exist_ok=True)
    temporary_path = None
    try:
        with tempfile.NamedTemporaryFile(
            mode="wb",
            prefix=output_path.name + ".",
            suffix=".tmp",
            dir=output_path.parent,
            delete=False,
        ) as output:
            temporary_path = Path(output.name)
            output.write(HEADER.pack(MAGIC, VERSION, 0, 0.0))

            for obj in sorted(meshes, key=lambda item: item.name):
                evaluated = obj.evaluated_get(depsgraph)
                mesh = evaluated.to_mesh(preserve_all_data_layers=True, depsgraph=depsgraph)
                try:
                    mesh.calc_loop_triangles()
                    matrix = evaluated.matrix_world
                    normal_matrix = matrix.to_3x3().inverted_safe().transposed()
                    source_vertex_count += len(mesh.vertices)

                    for triangle in mesh.loop_triangles:
                        polygon = mesh.polygons[triangle.polygon_index]
                        material = None
                        if len(obj.material_slots) > 0 and polygon.material_index < len(obj.material_slots):
                            material = obj.material_slots[polygon.material_index].material
                        color = material_color(material)
                        alpha = material_alpha(material)

                        for loop_index in triangle.loops:
                            source_vertex = mesh.vertices[mesh.loops[loop_index].vertex_index]
                            position = matrix @ source_vertex.co - origin
                            if hasattr(mesh, "corner_normals"):
                                source_normal = mesh.corner_normals[loop_index].vector
                            else:
                                source_normal = triangle.normal
                            normal = (normal_matrix @ source_normal).normalized()
                            if normal.length_squared <= 1.0e-12:
                                normal = (normal_matrix @ triangle.normal).normalized()
                            radius = max(radius, position.length)
                            vertex = (
                                position.x, position.y, position.z,
                                normal.x, normal.y, normal.z,
                                color[0], color[1], color[2], alpha,
                            )
                            if not all(math.isfinite(value) for value in vertex):
                                raise ValueError(
                                    "collection '%s' contains non-finite vertex data" % collection.name
                                )
                            output.write(VERTEX.pack(*vertex))
                            vertex_count += 1
                        triangle_count += 1
                finally:
                    evaluated.to_mesh_clear()

            if vertex_count == 0:
                raise ValueError("collection '%s' produced no triangles" % collection.name)

            output.seek(0)
            output.write(HEADER.pack(MAGIC, VERSION, vertex_count, radius))
        os.replace(temporary_path, output_path)
    finally:
        if temporary_path is not None and temporary_path.exists():
            temporary_path.unlink()

    print(
        "Exported %s: %d source vertices, %d triangles, %d S3DF vertices, radius %.3f"
        % (
            output_path,
            source_vertex_count,
            triangle_count,
            vertex_count,
            radius,
        )
    )


def main():
    args = parse_args()
    blend_paths = resolve_blend_paths(args)
    if args.collection and len(blend_paths) != 1:
        raise ValueError("--collection can only be used with one .blend file")

    origin_overrides = dict(args.origin)
    request_build_output = args.output
    if not request_build_output.is_absolute():
        request_build_output = (Path.cwd() / request_build_output).resolve()

    output_is_file = request_build_output.suffix.lower() == ".s3df"
    if output_is_file and len(blend_paths) != 1:
        raise ValueError(
            "an --output ending in .s3df requires exactly one model .blend; "
            "use an output directory for batch conversion"
        )
    output_directory = (
        request_build_output.parent if output_is_file else request_build_output
    )
    output_directory.mkdir(parents=True, exist_ok=True)

    exported = []
    output_paths = set()
    for blend_path in blend_paths:
        load_blend(blend_path)
        if args.list_collections:
            models = requested_models(
                args.collection,
                args.include_hidden,
            )
            print("%s:" % blend_path.name)
            for collection, meshes in models:
                print("  %s (%d mesh object%s)" % (
                    collection.name,
                    len(meshes),
                    "" if len(meshes) == 1 else "s",
                ))
            continue

        try:
            models = automatic_models(
                blend_path,
                args.collection,
                args.include_hidden,
            )
        except ValueError as error:
            if args.collection:
                raise
            print("Skipping %s: %s" % (blend_path.name, error))
            continue

        if not models:
            print(
                "Skipping %s: no exportable mesh collections found."
                % blend_path.name
            )
            continue

        if len(models) != 1:
            choices = ", ".join(collection.name for collection, _ in models)
            raise ValueError(
                "'%s' selected %d model collections (%s); one .blend must "
                "correspond to one .s3df"
                % (blend_path.name, len(models), choices)
            )

        collection, meshes = models[0]
        if collection.name in origin_overrides:
            origin = Vector(origin_overrides[collection.name])
        else:
            mode = args.origin_mode or ("object" if len(meshes) == 1 else "bounds")
            origin = automatic_origin(collection, meshes, mode)

        output_path = (
            request_build_output
            if output_is_file
            else output_directory / output_filename(blend_path)
        )
        if output_path in output_paths:
            raise ValueError("multiple blend files resolve to output file '%s'" % output_path)
        output_paths.add(output_path)
        export_collection(collection, meshes, output_path, origin)
        exported.append(output_path)

    if args.list_collections:
        return
    if not exported:
        raise ValueError("no exportable models found")

    print(
        "Exported %d model(s) from %d scanned blend file(s)"
        % (len(exported), len(blend_paths))
    )


if __name__ == "__main__":
    try:
        main()
    except Exception as error:
        print("S3DF export failed: %s" % error, file=sys.stderr)
        raise
