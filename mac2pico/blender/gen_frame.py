#!/usr/bin/env python3
"""gen_frame.py — parametric picture-frame generator for pico-quilt-frame (M2.0).

Runs headless:  blender --background --python gen_frame.py -- [options]

Options (after `--`):
  --params PATH    frame-params.json (default: next to this script)
  --variant NAME   variant to build (default: first variant, or --all to do all)
  --all            build every variant (each gets its own .glb + optional preview)
  --out PATH       output GLB (default: ../assets/frame-<variant>.glb)
  --render PATH    also render a preview PNG (default: ../evidence/frame-<variant>-preview.png)
  --no-render      skip the preview render
  --check          only validate the schema, build nothing

Design rules (mac2pico/PLAN.md §6):
  * frame-params.json is the SINGLE SOURCE OF TRUTH (Blender / web / PICO reuse).
  * no hand-modeling: change a parameter, re-run this script.
  * the exported GLB bounding box must equal outerWidth × outerHeight (±0.01 cm);
    vertex/face counts are echoed for the record.

Scene conventions (Z-up inside Blender; glTF export converts to +Y up):
  * frame centre at origin, frame face toward −Y (viewer side), wall at +Y.
  * border occupies y ∈ [−edgeDepth/2, +edgeDepth/2]; back panel and hanging
    hardware sit at the +Y side; the wall plane (preview only) is at
    y = edgeDepth/2 + standoff.
"""

import json
import math
import os
import sys

HERE = os.path.dirname(os.path.abspath(__file__))

# ── argument parsing (works both under Blender and standalone --check) ───────

def parse_args(argv):
    opts = {
        "params": os.path.join(HERE, "frame-params.json"),
        "variant": None,
        "all": False,
        "out": None,
        "render": None,
        "no_render": False,
        "check": False,
    }
    i = 0
    while i < len(argv):
        a = argv[i]
        if a == "--params":
            i += 1; opts["params"] = argv[i]
        elif a == "--variant":
            i += 1; opts["variant"] = argv[i]
        elif a == "--all":
            opts["all"] = True
        elif a == "--out":
            i += 1; opts["out"] = argv[i]
        elif a == "--render":
            i += 1; opts["render"] = argv[i]
        elif a == "--no-render":
            opts["no_render"] = True
        elif a == "--check":
            opts["check"] = True
        elif a in ("-h", "--help"):
            print(__doc__)
            sys.exit(0)
        else:
            raise SystemExit(f"gen_frame.py: unknown argument {a}")
        i += 1
    return opts


def load_params(path):
    with open(path, "r", encoding="utf-8") as f:
        doc = json.load(f)
    if doc.get("schema") != 1:
        raise SystemExit(f"unsupported frame-params schema: {doc.get('schema')}")
    if doc.get("units") != "cm":
        raise SystemExit(f"unsupported units: {doc.get('units')}")
    return doc


def resolve_variant(doc, name):
    defaults = doc.get("defaults", {})
    variants = doc.get("variants", {})
    if not variants:
        raise SystemExit("frame-params.json has no variants")
    if name is None:
        name = next(iter(variants))
    if name not in variants:
        raise SystemExit(f"variant '{name}' not found (have: {', '.join(variants)})")
    v = dict(variants[name])
    # merge defaults (shallow; mat/hanging merged one level deep)
    for k, dv in defaults.items():
        if k not in v:
            v[k] = dv
        elif isinstance(dv, dict) and isinstance(v[k], dict):
            merged = dict(dv)
            merged.update(v[k])
            v[k] = merged
    # validate required + ranges
    required = ["name", "outerWidth", "outerHeight", "edgeWidth", "edgeProfile", "edgeDepth"]
    for k in required:
        if k not in v:
            raise SystemExit(f"variant '{name}': missing field '{k}'")
    if v["outerWidth"] <= 0 or v["outerHeight"] <= 0:
        raise SystemExit(f"variant '{name}': outerWidth/outerHeight must be > 0")
    if not (0 < v["edgeWidth"] < min(v["outerWidth"], v["outerHeight"]) / 2):
        raise SystemExit(f"variant '{name}': edgeWidth out of range")
    if v["edgeDepth"] <= 0:
        raise SystemExit(f"variant '{name}': edgeDepth must be > 0")
    if v["edgeProfile"] not in ("flat", "round", "bevel"):
        raise SystemExit(f"variant '{name}': edgeProfile must be flat|round|bevel")
    mat = v.get("mat", {})
    if mat.get("enabled"):
        if not (0 < mat.get("width", 0) < (min(v["outerWidth"], v["outerHeight"]) - 2 * v["edgeWidth"]) / 2):
            raise SystemExit(f"variant '{name}': mat.width out of range")
    hang = v.get("hanging", {})
    if hang.get("points") not in (1, 2):
        raise SystemExit(f"variant '{name}': hanging.points must be 1 or 2")
    return v


# ── Blender scene construction ───────────────────────────────────────────────

def build_scene(bpy, v):
    """Build the frame at the origin. Returns (exported_objects, stats)."""
    import bmesh  # noqa: F401  (available under Blender)

    W = float(v["outerWidth"])
    H = float(v["outerHeight"])
    b = float(v["edgeWidth"])
    d = float(v["edgeDepth"])
    profile = v["edgeProfile"]
    standoff = float(v.get("standoff", 0))
    mat = v.get("mat", {})
    hang = v.get("hanging", {})

    # wipe the default scene
    bpy.ops.wm.read_factory_settings(use_empty=True)
    scene = bpy.context.scene
    scene.unit_settings.system = "METRIC"
    scene.unit_settings.scale_length = 0.01  # 1 BU = 1 cm

    def material(name, color_hex, roughness=0.6, metallic=0.0):
        m = bpy.data.materials.new(name)
        m.use_nodes = True
        bsdf = m.node_tree.nodes.get("Principled BSDF")
        r = int(color_hex[1:3], 16) / 255.0
        g = int(color_hex[3:5], 16) / 255.0
        bl = int(color_hex[5:7], 16) / 255.0
        # sRGB → linear approximation (good enough for previews)
        def to_linear(c):
            return c / 12.92 if c <= 0.04045 else ((c + 0.055) / 1.055) ** 2.4
        bsdf.inputs["Base Color"].default_value = (to_linear(r), to_linear(g), to_linear(bl), 1.0)
        bsdf.inputs["Roughness"].default_value = roughness
        bsdf.inputs["Metallic"].default_value = metallic
        return m

    frame_mat = material("FrameWood", "#5c4033", roughness=0.55)
    back_mat = material("BackPanel", "#26221e", roughness=0.9)
    mat_mat = material("MatBoard", mat.get("color", "#f5f1e8"), roughness=0.85)
    hw_mat = material("HangingHardware", "#8a8a8a", roughness=0.35, metallic=0.8)

    exported = []

    def add_box(name, cx, cy, cz, sx, sy, sz, m, bevel=None):
        """Axis-aligned box centred at (cx,cy,cz) with sizes (sx,sy,sz), cm."""
        mesh = bpy.data.meshes.new(name)
        hx, hy, hz = sx / 2, sy / 2, sz / 2
        verts = [
            (cx - hx, cy - hy, cz - hz), (cx + hx, cy - hy, cz - hz),
            (cx + hx, cy + hy, cz - hz), (cx - hx, cy + hy, cz - hz),
            (cx - hx, cy - hy, cz + hz), (cx + hx, cy - hy, cz + hz),
            (cx + hx, cy + hy, cz + hz), (cx - hx, cy + hy, cz + hz),
        ]
        faces = [
            (0, 1, 2, 3), (4, 7, 6, 5), (0, 4, 5, 1),
            (1, 5, 6, 2), (2, 6, 7, 3), (3, 7, 4, 0),
        ]
        mesh.from_pydata(verts, [], faces)
        mesh.update()
        obj = bpy.data.objects.new(name, mesh)
        scene.collection.objects.link(obj)
        obj.data.materials.append(m)
        if bevel:
            mod = obj.modifiers.new("Bevel", "BEVEL")
            mod.width = bevel
            mod.segments = 6 if profile == "round" else 1
            mod.limit_method = "ANGLE"
            mod.angle_limit = math.radians(30)
        exported.append(obj)
        return obj

    # ── border: top/bottom full-width, left/right in between (no mitres) ────
    bevel_width = None
    if profile == "round":
        bevel_width = min(b, d) * 0.45
    elif profile == "bevel":
        bevel_width = min(b, d) * 0.18

    add_box("BorderTop", 0, 0, H / 2 - b / 2, W, d, b, frame_mat, bevel_width)
    add_box("BorderBottom", 0, 0, -H / 2 + b / 2, W, d, b, frame_mat, bevel_width)
    inner_h = H - 2 * b
    add_box("BorderLeft", -W / 2 + b / 2, 0, 0, b, d, inner_h, frame_mat, bevel_width)
    add_box("BorderRight", W / 2 - b / 2, 0, 0, b, d, inner_h, frame_mat, bevel_width)

    # ── back panel (fills the opening, sits at the back of the border) ──────
    open_w, open_h = W - 2 * b, H - 2 * b
    add_box("BackPanel", 0, d / 2 - 0.15, 0, open_w, 0.3, open_h, back_mat)

    # ── mat ring (optional; thin boards just in front of the back panel) ────
    if mat.get("enabled"):
        m = float(mat["width"])
        art_w, art_h = open_w - 2 * m, open_h - 2 * m
        if art_w <= 0 or art_h <= 0:
            raise SystemExit(f"variant '{v['name']}': mat leaves no art opening")
        y = d / 2 - 0.45
        t = 0.12
        # four boards around the art opening
        add_box("MatTop", 0, y, open_h / 2 - m / 2, open_w, t, m, mat_mat)
        add_box("MatBottom", 0, y, -open_h / 2 + m / 2, open_w, t, m, mat_mat)
        add_box("MatLeft", -open_w / 2 + m / 2, y, 0, m, t, art_h, mat_mat)
        add_box("MatRight", open_w / 2 - m / 2, y, 0, m, t, art_h, mat_mat)

    # ── hanging hardware: small cylinders on the back ───────────────────────
    pts = int(hang.get("points", 2))
    spread = float(hang.get("xSpread", 0.25))
    inset = float(hang.get("insetFromTop", 8.0))
    hw_z = H / 2 - inset
    xs = [0.0] if pts == 1 else [-spread * W, spread * W]
    for idx, x in enumerate(xs):
        bpy.ops.mesh.primitive_cylinder_add(
            vertices=16, radius=0.5, depth=1.0,
            location=(x, d / 2 + 0.5, hw_z),
            rotation=(math.radians(90), 0, 0),
        )
        cyl = bpy.context.active_object
        cyl.name = f"HangingPoint{idx}"
        cyl.data.materials.append(hw_mat)
        exported.append(cyl)

    bpy.context.view_layer.update()

    # ── stats from evaluated meshes (modifiers applied) ──────────────────────
    depsgraph = bpy.context.evaluated_depsgraph_get()
    verts = faces = 0
    minx = miny = minz = 1e9
    maxx = maxy = maxz = -1e9
    for obj in exported:
        ev = obj.evaluated_get(depsgraph)
        me = ev.to_mesh()
        verts += len(me.vertices)
        faces += len(me.polygons)
        for vt in me.vertices:
            co = ev.matrix_world @ vt.co
            minx, miny, minz = min(minx, co.x), min(miny, co.y), min(minz, co.z)
            maxx, maxy, maxz = max(maxx, co.x), max(maxy, co.y), max(maxz, co.z)
        ev.to_mesh_clear()
    stats = {
        "vertices": verts,
        "faces": faces,
        "bboxMin": [minx, miny, minz],
        "bboxMax": [maxx, maxy, maxz],
        "sizeX": maxx - minx,
        "sizeY": maxy - miny,
        "sizeZ": maxz - minz,
    }
    return exported, stats, standoff


def validate_bbox(v, stats):
    W, H = float(v["outerWidth"]), float(v["outerHeight"])
    d = float(v["edgeDepth"])
    # X/Z extents must equal the outer frame size (hardware is inside the outline)
    if abs(stats["sizeX"] - W) > 0.01 or abs(stats["sizeZ"] - H) > 0.01:
        raise SystemExit(
            f"variant '{v['name']}': bounding box {stats['sizeX']:.3f}×{stats['sizeZ']:.3f} "
            f"!= schema {W}×{H} (tolerance 0.01 cm)"
        )
    # Y extent: border depth plus hardware protrusion at the back (≤ ~1.2 cm)
    if not (d <= stats["sizeY"] <= d + 2.0):
        raise SystemExit(
            f"variant '{v['name']}': depth extent {stats['sizeY']:.3f} outside [{d}, {d + 2.0}]"
        )


def export_glb(bpy, objects, path):
    for obj in bpy.data.objects:
        obj.select_set(False)
    for obj in objects:
        obj.select_set(True)
    bpy.context.view_layer.objects.active = objects[0]
    os.makedirs(os.path.dirname(path), exist_ok=True)
    bpy.ops.export_scene.gltf(
        filepath=path,
        use_selection=True,
        export_apply=True,      # apply bevel modifiers
        export_yup=True,        # glTF +Y up
        export_materials="EXPORT",
    )


def render_preview(bpy, v, objects, path, standoff):
    """Preview-only scene: wall + light + camera; the frame stays at origin."""
    scene = bpy.context.scene
    W, H = float(v["outerWidth"]), float(v["outerHeight"])
    d = float(v["edgeDepth"])

    # wall plane behind the frame (wall at y = d/2 + standoff, facing −Y)
    bpy.ops.mesh.primitive_plane_add(size=1, location=(0, d / 2 + standoff, 0),
                                     rotation=(math.radians(90), 0, 0))
    wall = bpy.context.active_object
    wall.name = "PreviewWall"
    wall.scale = (max(W * 6, 300), max(H * 6, 300), 1)
    wm = bpy.data.materials.new("Wall")
    wm.use_nodes = True
    bsdf = wm.node_tree.nodes.get("Principled BSDF")
    bsdf.inputs["Base Color"].default_value = (0.82, 0.80, 0.76, 1.0)
    bsdf.inputs["Roughness"].default_value = 0.95
    wall.data.materials.append(wm)

    # art placeholder inside the opening (preview only)
    b = float(v["edgeWidth"])
    mat = v.get("mat", {})
    m = float(mat.get("width", 0)) if mat.get("enabled") else 0.0
    art_w = W - 2 * b - 2 * m
    art_h = H - 2 * b - 2 * m
    if art_w > 0 and art_h > 0:
        bpy.ops.mesh.primitive_plane_add(size=1, location=(0, d / 2 - 0.6, 0),
                                         rotation=(math.radians(90), 0, 0))
        art = bpy.context.active_object
        art.name = "PreviewArt"
        art.scale = (art_w, art_h, 1)
        am = bpy.data.materials.new("Art")
        am.use_nodes = True
        ab = am.node_tree.nodes.get("Principled BSDF")
        ab.inputs["Base Color"].default_value = (0.35, 0.45, 0.6, 1.0)
        ab.inputs["Roughness"].default_value = 0.8
        art.data.materials.append(am)

    # lights
    sun_data = bpy.data.lights.new("Sun", type="SUN")
    sun_data.energy = 3.0
    sun = bpy.data.objects.new("Sun", sun_data)
    sun.rotation_euler = (math.radians(55), math.radians(-15), math.radians(-30))
    scene.collection.objects.link(sun)
    area_data = bpy.data.lights.new("Fill", type="AREA")
    area_data.energy = 800
    area_data.size = max(W, H) * 2
    area = bpy.data.objects.new("Fill", area_data)
    area.location = (-W, -H * 1.5, H * 0.4)
    area.rotation_euler = (math.radians(70), 0, math.radians(-25))
    scene.collection.objects.link(area)

    # world
    world = bpy.data.worlds.new("World")
    world.use_nodes = True
    world.node_tree.nodes["Background"].inputs["Color"].default_value = (0.9, 0.9, 0.92, 1.0)
    world.node_tree.nodes["Background"].inputs["Strength"].default_value = 0.6
    scene.world = world

    # camera: front-left, slightly above centre, framing the whole frame
    cam_data = bpy.data.cameras.new("Camera")
    cam_data.lens = 50
    cam = bpy.data.objects.new("Camera", cam_data)
    dist = max(W, H) * 2.2
    cam.location = (W * 0.55, -dist, H * 0.18)
    scene.collection.objects.link(cam)
    scene.camera = cam
    # aim at frame centre
    direction = (0, 0, 0)
    import mathutils
    look = mathutils.Vector(direction) - cam.location
    cam.rotation_euler = look.to_track_quat("-Z", "Y").to_euler()

    # render settings
    for eng in ("BLENDER_EEVEE_NEXT", "BLENDER_EEVEE", "BLENDER_WORKBENCH"):
        try:
            scene.render.engine = eng
            break
        except TypeError:
            continue
    scene.render.resolution_x = 1280
    scene.render.resolution_y = 960
    scene.render.image_settings.file_format = "PNG"
    scene.render.filepath = path
    os.makedirs(os.path.dirname(path), exist_ok=True)
    bpy.ops.render.render(write_still=True)


def main():
    # Blender passes script args after `--`; standalone runs get plain argv.
    argv = sys.argv[1:]
    if "--" in argv:
        argv = argv[argv.index("--") + 1:]
    opts = parse_args(argv)

    doc = load_params(opts["params"])
    if opts["all"]:
        names = list(doc["variants"].keys())
    else:
        names = [opts["variant"]] if opts["variant"] else [next(iter(doc["variants"]))]

    for name in names:
        v = resolve_variant(doc, name)
        print(f"[frame] variant={name} W={v['outerWidth']} H={v['outerHeight']} "
              f"edge={v['edgeWidth']}({v['edgeProfile']}) depth={v['edgeDepth']} "
              f"mat={v.get('mat', {}).get('enabled')} standoff={v.get('standoff')} "
              f"hanging={v.get('hanging', {}).get('points')} viewCenterHeight={v.get('viewCenterHeight')}")
        if opts["check"]:
            print(f"[frame] {name}: schema OK")
            continue

        import bpy  # deferred so --check works without Blender

        objects, stats, standoff = build_scene(bpy, v)
        validate_bbox(v, stats)
        print(f"[frame] {name}: bbox size = {stats['sizeX']:.3f} × {stats['sizeY']:.3f} × "
              f"{stats['sizeZ']:.3f} cm (schema {v['outerWidth']}×{v['edgeDepth']}×{v['outerHeight']}) ✓")
        print(f"[frame] {name}: vertices={stats['vertices']} faces={stats['faces']}")

        out = opts["out"] or os.path.join(HERE, "..", "assets", f"frame-{name}.glb")
        if not opts["all"] and opts["out"]:
            pass  # explicit --out honored for single-variant builds
        export_glb(bpy, objects, os.path.abspath(out))
        print(f"[frame] {name}: exported {os.path.abspath(out)}")

        if not opts["no_render"]:
            prev = opts["render"] or os.path.join(HERE, "..", "evidence", f"frame-{name}-preview.png")
            render_preview(bpy, v, objects, os.path.abspath(prev), standoff)
            print(f"[frame] {name}: preview {os.path.abspath(prev)}")

    print("[frame] done")


if __name__ == "__main__":
    main()
