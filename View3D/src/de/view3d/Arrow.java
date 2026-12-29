/*
 *  This program developed in Java is based on the netbeans platform and is used
 *  to design and to analyse composite structures by means of analytical and 
 *  numerical methods.
 * 
 *  Further information can be found here:
 *  http://www.elamx.de
 *    
 *  Copyright (C) 2021 Technische Universität Dresden - Andreas Hauffe
 * 
 *  This file is part of eLamX².
 *
 *  eLamX² is free software: you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation, either version 3 of the License, or
 *  (at your option) any later version.
 *
 *  eLamX² is distributed in the hope that it will be useful,
 *  but WITHOUT ANY WARRANTY; without even the implied warranty of
 *  MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *  GNU General Public License for more details.
 *
 *  You should have received a copy of the GNU General Public License
 *  along with eLamX².  If not, see <http://www.gnu.org/licenses/>.
 */
package de.view3d;

import de.view3d.scene.ColorRGBA;
import de.view3d.scene.Node;
import de.view3d.scene.Solid;
import de.view3d.scene.Transform;
import de.view3d.scene.Vector3;

/**
 * Pfeil mit einer oder zwei Spitzen.
 *
 * @author Andreas Hauffe
 */
public class Arrow extends Node {

    private static final double EPS = 1.0e-7;

    private static final float CONE_LENGTH = 0.03f;
    private static final float CONE_RADIUS = 0.012f;

    private static final float CYLINDER_LENGTH = 0.045f;
    private static final float CYLINDER_RADIUS = 0.0065f;

    public Arrow(ArrowData data) {
        this(data, ColorRGBA.RED);
    }

    @SuppressWarnings("this-escape")
    public Arrow(ArrowData data, ColorRGBA color) {
        double size = data.getSize();
        int cones = data.getNumberOfCones() == 1 ? 1 : 2;

        // Der Pfeil zeigt in Richtung der lokalen y-Achse
        Vector3 yDir = data.getDirectionAsVector3().normalize();
        Vector3 other = 1.0 - Math.abs(yDir.z()) < EPS ? new Vector3(1.0, 0.0, 0.0) : new Vector3(0.0, 0.0, 1.0);
        Vector3 xDir = yDir.cross(other).normalize();
        setTransform(Transform.axes(xDir, yDir, xDir.cross(yDir), data.getPositionAsVector3()));

        double length = size * (CYLINDER_LENGTH + cones * CONE_LENGTH);
        double tip = data.getPos_ref() == ArrowData.POSREF_TAIL ? length : 0.0;
        double end = tip - length;
        double shaft = end + size * CYLINDER_LENGTH;
        double r = size * CYLINDER_RADIUS;
        Solid solid = new Solid(16)
                .frustum(end, 0.0, end, r)
                .frustum(end, r, shaft, r);
        for (int i = 0; i < cones; i++) {
            double base = shaft + i * size * CONE_LENGTH;
            solid.frustum(base, 0.0, base, size * CONE_RADIUS)
                    .frustum(base, size * CONE_RADIUS, base + size * CONE_LENGTH, 0.0);
        }
        attachChild(solid.build(color.withAlpha(0.8f)));
    }

    public static float getLength() {
        return CONE_LENGTH + CYLINDER_LENGTH;
    }
}
