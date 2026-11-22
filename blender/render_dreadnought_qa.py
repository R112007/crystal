"""Render deterministic multi-angle QA stills for the reforged dreadnought."""

from pathlib import Path

import bpy
from mathutils import Matrix, Vector


ROOT = Path(__file__).resolve().parents[1]
OUTPUT = ROOT / "build"


def aim(camera, location, target=(0.0, 0.0, 0.0), up_hint=(0.0, 1.0, 0.0)):
    camera.location = location
    forward = (Vector(target) - camera.location).normalized()
    right = forward.cross(Vector(up_hint))
    if right.length < 1.0e-6:
        right = Vector((1.0, 0.0, 0.0))
    right.normalize()
    up = right.cross(forward).normalized()
    camera.matrix_world = Matrix.Translation(camera.location) @ Matrix((
        right,
        up,
        -forward,
    )).transposed().to_4x4()


def render(camera, name, location, lens, up_hint=(0.0, 1.0, 0.0)):
    scene = bpy.context.scene
    aim(camera, location, up_hint=up_hint)
    camera.data.lens = lens
    scene.render.filepath = str(OUTPUT / name)
    bpy.ops.render.render(write_still=True)
    print("Rendered %s" % scene.render.filepath, flush=True)


def main():
    OUTPUT.mkdir(parents=True, exist_ok=True)
    scene = bpy.context.scene
    camera = bpy.data.objects.get("PreviewCamera")
    if camera is None:
        raise RuntimeError("PreviewCamera is missing from dreadnought.blend")

    scene.render.resolution_x = 1400
    scene.render.resolution_y = 800
    scene.render.resolution_percentage = 100
    scene.render.image_settings.file_format = "PNG"

    render(camera, "dreadnought-three-quarter.png", (-40.0, 20.0, 24.0), 55.0)
    render(camera, "dreadnought-side.png", (-58.0, 5.0, 0.0), 52.0)
    render(camera, "dreadnought-top.png", (0.001, 62.0, 0.001), 50.0,
           up_hint=(0.0, 0.0, 1.0))
    render(camera, "dreadnought-bow.png", (12.0, 10.0, 48.0), 58.0)


if __name__ == "__main__":
    main()
