# Inspect and export a scan

Open a completed scan and choose the model viewer. The coloured mesh is the geometry produced by reconstruction, not a thumbnail. The grid and viewport lighting are inspection aids; they are not added to exports.

- **Orbit** with one finger. **Pan** with two fingers; pinch them together or apart to zoom. Double-tap or use the framing icon to fit the model. The same operations are exposed as TalkBack actions. With a keyboard, use arrow keys to orbit, Shift + arrows to pan, + / − to zoom and Home to fit.
- Tap **Perspective** to jump to a three-quarter view or orthographic front, right or top. Use Surface for the coloured model, Points for vertices, and Wire for visible triangle edges. If a PLY has no triangles, only Points is available.
- The half-filled-circle button changes the backdrop between carbon, chalk and pure black. Grid labels show the distance between lines in the underlying coordinate system. Black disables the reference grid.
- **Scan information** gives the actual vertex and triangle counts, source frames and method when available, axis-aligned bounds, and reconstruction warnings. These bounds describe the mesh, not a precision measurement. Metric tracking is estimated; untracked reconstruction has arbitrary scale. Calibrate to a known length before measuring.

## Trim background geometry

Select **Trim**, then choose the X, Y (height), or Z axis. Adjust the Start and End sliders for that axis to keep only the desired region. The units displayed refer to the unchanged scan coordinates. Each stopped/settled adjustment updates the actual geometry asynchronously; orbit and inspect the filtered model using the same camera and grid. The counts update when that preview is ready.

Triangles are kept only when all three of their original vertices are within the selected bounds. Boundary-crossing triangles are removed rather than partially clipped, so a coarse mesh can have a jagged edge. There is no hole filling, smoothing, added surface, colour generation or invented cap. Point-only scans keep individual points that lie within the bounds. Empty trims cannot be accepted or exported. **Reset** restores all bounds; **Cancel** restores the selection from before you opened the editor. **Done** accepts the preview but does not modify the source. Save the selected geometry with **Export trim** (GLB or PLY); open the original scan again to discard the preview.

Trimming has an additional conservative memory limit (500,000 vertices, 1,500,000 faces and an available-heap check). These limits are unrelated to reconstruction accuracy. 

## Export

Tap **Export model** and select a format, then choose a destination in Android's document picker. A local folder keeps the result offline. If you choose a third-party cloud document provider installed on your phone, that provider manages the new copy. PhotoRender does not upload the scan itself.

| Format | Contents and Blender workflow |
| --- | --- |
| GLB | A single glTF 2.0 binary scene containing positions, triangle topology and vertex colours; points-only input produces a point primitive. In Blender, use **File → Import → glTF 2.0**. An unlit, double-sided vertex-colour material preserves the captured RGB without requiring external image files. Source coordinates are not silently rescaled; glTF's Y-up orientation is converted by Blender. The GLB records estimated/relative/unknown scale as a metadata extra. |
| PLY | A byte-for-byte copy of the validated ASCII model file, with RGB on vertices (or a new ASCII file containing only the selected vertices and triangles if trimming). Use **File → Import → Stanford PLY**. This format has no material or texture atlas. If the geometry looks grey, select its imported colour attribute in Blender's viewport or material. Configure axes for your use: the capture convention is Y up. |

The file picker can ask whether to replace an existing document. Cancelling leaves the private original unchanged. If a storage provider fails partway through saving, the selected export may be incomplete; check that copy and save again. No storage-wide permission is required.

The viewer validates the project path, coordinates, vertex colours, triangle indices, and memory budget before GPU upload. Rendering uses OpenGL ES 3, a depth buffer, GPU-resident indexed geometry and render-on-demand. Wire buffers are allocated only if requested. PLY is not a general-purpose model import route: the viewer consumes the reconstruction's coloured ASCII PLY contract.

## Repeatable checks

Run `tests/viewer/run.sh` from the repository root. Java tests cover parser failures, a colour/coordinate reference tetrahedron, point-only geometry and PLY preservation. Python independently verifies GLB headers, accessors and values. With Blender installed, an actual headless import checks geometry counts, shape distances and sRGB colours from both formats. If host EGL/GLES development tools are present, an offscreen GPU test compiles the production shaders and checks distinct readbacks for indexed surfaces, points and visible edges. Host tests do not establish physical phone performance or sensor accuracy.
