/**
 * Runtime support for models exported from Blender.
 *
 * <p>The game does not parse a binary {@code .blend} file directly. Instead,
 * Blender exports a compact {@code .s3df} triangle mesh which contains positions,
 * normals and per-vertex RGBA colors. This package validates and uploads that
 * format, shares GPU resources through a cache, and renders model instances
 * with a common shader.
 *
 * <p>This package is independent of the starship implementation. Any Crystal
 * system can load a model relative to a mod root, place a
 * {@link crystal.blender.BlenderModelInstance} in the world and render it.
 * Model creation and disposal must happen on the client render thread while an
 * OpenGL context is available.
 */
package crystal.blender;
