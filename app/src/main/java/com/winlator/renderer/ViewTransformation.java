package com.winlator.renderer;

import com.winlator.math.XForm;

public class ViewTransformation {
    private int outerWidth;
    private int outerHeight;
    private int innerWidth;
    private int innerHeight;
    public int viewOffsetX;
    public int viewOffsetY;
    public int viewWidth;
    public int viewHeight;
    public float aspect;
    public float sceneScaleX;
    public float sceneScaleY;
    public float sceneOffsetX;
    public float sceneOffsetY;

    /**
     * The smallest surface for a view of [outerWidth] x [outerHeight] that shows the inner picture pixel by pixel, with the bars
     * beside it unless [stretched]. Null: the view itself is not larger.
     */
    public static int[] smallSurface(int outerWidth, int outerHeight, int innerWidth, int innerHeight, boolean stretched) {
        int width = innerWidth, height = innerHeight;
        if (!stretched) { // rounded up, or update() would shrink the picture
            if ((long)outerWidth * innerHeight > (long)outerHeight * innerWidth) width = (int)Math.ceil((double)outerWidth * innerHeight / outerHeight);
            else height = (int)Math.ceil((double)outerHeight * innerWidth / outerWidth);
        }
        return width < outerWidth && height < outerHeight ? new int[]{width, height} : null;
    }

    public void update(int outerWidth, int outerHeight, int innerWidth, int innerHeight) {
        this.outerWidth = Math.max(1, outerWidth);
        this.outerHeight = Math.max(1, outerHeight);
        this.innerWidth = Math.max(1, innerWidth);
        this.innerHeight = Math.max(1, innerHeight);
        outerWidth = this.outerWidth;
        outerHeight = this.outerHeight;
        innerWidth = this.innerWidth;
        innerHeight = this.innerHeight;
        aspect = Math.min((float)outerWidth / innerWidth, (float)outerHeight / innerHeight);
        viewWidth = (int)Math.ceil(innerWidth * aspect);
        viewHeight = (int)Math.ceil(innerHeight * aspect);
        viewOffsetX = (int)((outerWidth - innerWidth * aspect) * 0.5f);
        viewOffsetY = (int)((outerHeight - innerHeight * aspect) * 0.5f);

        sceneScaleX = (innerWidth * aspect) / outerWidth;
        sceneScaleY = (innerHeight * aspect) / outerHeight;
        sceneOffsetX = (innerWidth - innerWidth * sceneScaleX) * 0.5f;
        sceneOffsetY = (innerHeight - innerHeight * sceneScaleY) * 0.5f;
    }
    
    /**
     * Inverse of the renderer mapping, used to map Android touch coordinates into X screen space.
     * Fitted mode removes the centered viewport offset before scaling; fullscreen stretches each axis.
     */
    public float[] makeInputTransform(float[] transform, boolean fullscreen) {
        if (fullscreen) {
            return XForm.set(transform,
                (float)innerWidth / outerWidth, 0,
                0, (float)innerHeight / outerHeight,
                0, 0
            );
        }

        float inverseAspect = 1.0f / aspect;
        return XForm.set(transform,
            inverseAspect, 0,
            0, inverseAspect,
            -viewOffsetX * inverseAspect, -viewOffsetY * inverseAspect
        );
    }
}
