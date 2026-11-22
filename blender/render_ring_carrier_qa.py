"""Render close-up QA stills for the ring carrier segmented lamp blocks."""

from pathlib import Path

import bpy
from mathutils import Vector


ROOT = Path(__file__).resolve().parents[1]
OUTPUT_DIR = ROOT / "build"


def aim_camera(camera, location, target, lens, resolution, output):
    scene = bpy.context.scene
    camera.location = location
    camera.rotation_euler = (
        Vector(target) - camera.location
    ).to_track_quat("-Z", "Y").to_euler()
    camera.data.lens = lens
    scene.camera = camera
    scene.render.resolution_x = resolution[0]
    scene.render.resolution_y = resolution[1]
    scene.render.resolution_percentage = 100
    scene.render.image_settings.file_format = "PNG"
    scene.render.filepath = str(output)
    bpy.ops.render.render(write_still=True)


def main():
    scene = bpy.context.scene
    camera = bpy.data.objects.get("PreviewCamera")
    if camera is None:
        raise RuntimeError("PreviewCamera is missing from the ring-carrier file")

    OUTPUT_DIR.mkdir(parents=True, exist_ok=True)
    aim_camera(
        camera,
        (28.0, 11.0, 34.0),
        (0.0, 1.8, 0.0),
        68.0,
        (1200, 1000),
        OUTPUT_DIR / "ring-block-detail.png",
    )
    aim_camera(
        camera,
        (39.0, 31.0, 39.0),
        (0.0, 0.2, 0.0),
        62.0,
        (1200, 1000),
        OUTPUT_DIR / "ring-block-three-quarter.png",
    )
    aim_camera(
        camera,
        (20.0, -23.0, 22.0),
        (0.0, -5.7, 0.0),
        72.0,
        (1200, 1000),
        OUTPUT_DIR / "ring-emitter-detail.png",
    )
    aim_camera(
        camera,
        (38.0, -36.0, 42.0),
        (0.0, -4.2, 0.0),
        64.0,
        (1200, 1000),
        OUTPUT_DIR / "ring-emitter-oblique.png",
    )


if __name__ == "__main__":
    main()
