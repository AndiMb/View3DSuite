# View3DSuite

This [Netbeans Platform](https://netbeans.apache.org/) module suite contains the 3D view of [eLamX²](https://github.com/AndiMb/eLamX2).

The view is drawn by a small software renderer written in plain Java (`de.view3d.render`). It needs neither OpenGL nor native libraries and therefore works on every platform, in virtual machines and via remote desktop.

* `de.view3d` – the Swing component `View3D`, arrows and settings
* `de.view3d.scene` – elements of a scene: `Mesh` (quads), `Line`, `Point`, `Label`, `Node`
* `de.view3d.render` – the renderer (not public)
