# blender-s3df

`blender-s3df` is a standalone runtime and conversion library for colored,
triangle-only models exported from Blender. It does not depend on the starship,
planet, orbit or fleet code in Crystal.

## Contents

- `src/main/java/crystal/blender/`: S3DF validation, CPU parsing, GPU upload,
  model caching, placement instances and the shared lit shader.
- `tools/export_blend_to_s3df.py`: Blender-side converter. It reads `.blend`
  files without modifying or saving over them.
- `tools/export_blend_to_s3df.ps1`: Windows launcher that locates Blender and
  runs the converter from the consuming project root.

The produced runtime JAR is `build/libs/blender-s3df.jar`. The root Crystal
build copies the same artifact to `build/libs/blender-s3df.jar` and embeds the
library classes in the final mod JAR.

## Gradle dependency

When this directory is included as a Gradle subproject:

```kotlin
include(":blender-s3df")
```

```kotlin
dependencies {
    implementation(project(":blender-s3df"))
}
```

The library compiles against Mindustry/Arc classes as `compileOnly`; those
classes must be provided by the host game, just like any other Mindustry mod.

## Runtime API

```java
BlenderModelLibrary library = new BlenderModelLibrary(mod.root);
BlenderModel model = library.load("models/example.s3df");
BlenderModelRenderer renderer = new BlenderModelRenderer();
BlenderModelInstance instance = new BlenderModelInstance(model);

// Every frame, on the render thread with an active OpenGL context:
renderer.render(camera, worldTransform, instance);
```

`BlenderModelLibrary` caches models by normalized path. It owns every model it
loads and disposes them together. `BlenderModelRenderer` does not change depth,
blending or culling state; the surrounding renderer decides when to enable
those states.

Models can also be parsed or added without a mod root:

```java
BlenderModelData data = BlenderModelData.parse(bytes, "example.s3df");
BlenderModel model = BlenderModel.upload(data);
library.add("example.s3df", arbitraryArcFile);
```

All asset creation, upload and disposal must happen on the client render
thread while an OpenGL context is available.

## Convert a Blender file

Run from the consuming project root:

```powershell
& '.\blender-s3df\tools\export_blend_to_s3df.ps1' `
  -Blend 'blender\example.blend' `
  -Output 'assets\models'
```

Or invoke Blender directly on any platform:

```powershell
blender --background --python-exit-code 1 `
  --python 'blender-s3df\tools\export_blend_to_s3df.py' -- `
  --blend 'blender\example.blend' `
  --output 'assets\models'
```

Use `-ListCollections` or `--list-collections` to inspect a file without
writing an S3DF. The library requires one `.blend` to resolve to one model;
use `-Collection` or split multi-model files.

## S3DF version 1

The file starts with a 16-byte little-endian header:

```text
magic "S3DF" (uint32), version=1 (uint32),
vertex count (uint32), bounding radius (float32)
```

Ten float32 values follow for every triangle vertex:

```text
position XYZ, normal XYZ, color RGBA
```

The format stores expanded triangle vertices, not indexed meshes. RGB uses
sRGB values. Alpha is normally `1.0`; the runtime shader reserves `0.22` and
`0.42` as material tags for white and blue emissive light bands.
