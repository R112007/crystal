/**
 * Runtime support for models exported from Blender.
 *
 * <p>The game does not parse a binary {@code .blend} file directly. Instead,
 * Blender exports a compact {@code .s3df} triangle mesh which contains positions,
 * normals and per-vertex RGBA colors. This package validates and uploads that
 * format, shares GPU resources through a cache, and renders model instances
 * with a common shader.
 *
 * <p>This package is shipped as the standalone {@code blender-s3df} library.
 * It has no dependency on the starship implementation or other Crystal runtime
 * packages. Any Mindustry mod can load a model relative to a mod root, place a
 * {@link crystal.blender.BlenderModelInstance} in the world and render it.
 * Model creation and disposal must happen on the client render thread while an
 * OpenGL context is available.
 */
package crystal.blender;
