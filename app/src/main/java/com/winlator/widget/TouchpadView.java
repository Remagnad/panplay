package com.winlator.widget;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.StateListDrawable;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.PointerIcon;
import android.view.ViewParent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import com.winlator.core.XLog;
import com.winlator.math.Mathf;
import com.winlator.math.XForm;
import com.winlator.renderer.ViewTransformation;
import com.winlator.winhandler.MouseEventFlags;
import com.winlator.winhandler.WinHandler;
import com.winlator.xserver.Cursor;
import com.winlator.xserver.Pixmap;
import com.winlator.xserver.Pointer;
import com.winlator.xserver.Window;
import com.winlator.xserver.XServer;

import dev.zenithblue.panvklauncher.R;

public class TouchpadView extends View {
    private static final byte MAX_FINGERS = 4;
    private static final short MAX_TWO_FINGERS_SCROLL_DISTANCE = 350;
    public static final byte MAX_TAP_TRAVEL_DISTANCE = 10;
    public static final short MAX_TAP_MILLISECONDS = 200;
    public static final float CURSOR_ACCELERATION = 1.25f;
    public static final byte CURSOR_ACCELERATION_THRESHOLD = 6;
    private final Finger[] fingers = new Finger[MAX_FINGERS];
    private byte numFingers = 0;
    private float sensitivity = 1.0f;
    private boolean pointerButtonLeftEnabled = true;
    private boolean pointerButtonRightEnabled = true;
    private Finger fingerPointerButtonLeft;
    private Finger fingerPointerButtonRight;
    private float scrollAccumY = 0;
    private boolean scrolling = false;
    private final XServer xServer;
    private final PointerIcon hiddenPointerIcon;
    private PointerIcon rootPointerIcon;
    private Cursor cachedNativeCursor;
    private PointerIcon cachedNativePointerIcon;
    private boolean nativeCursorCacheReady;
    private boolean nativeMouseCursorActive;
    // The gamepad overlay is a sibling above this view and needs the same native cursor.
    private View pointerIconTarget;
    private Runnable fourFingersTapCallback;
    private final float[] xform = XForm.getInstance();
    // Absolute mode keeps the cursor under the finger; trackpad mode moves it by finger deltas.
    private boolean absoluteTouchMode = true;
    private int xformOuterWidth = -1;
    private int xformOuterHeight = -1;
    private boolean xformFullscreen;

    public TouchpadView(Context context, XServer xServer) {
        super(context);
        this.xServer = xServer;
        hiddenPointerIcon = PointerIcon.getSystemIcon(context, PointerIcon.TYPE_NULL);
        setPointerIcon(hiddenPointerIcon);
        absoluteTouchMode = "absolute".equals(context.getSharedPreferences("touch_input", Context.MODE_PRIVATE)
            .getString("mode", "absolute"));
        setLayoutParams(new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        setBackground(createTransparentBg());
        setClickable(true);
        setFocusable(true);
        setFocusableInTouchMode(false);
        updateXform(context.getResources().getDisplayMetrics().widthPixels, context.getResources().getDisplayMetrics().heightPixels, xServer.screenInfo.width, xServer.screenInfo.height);
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        updateXform(w, h, xServer.screenInfo.width, xServer.screenInfo.height);
    }

    private void updateXform(int outerWidth, int outerHeight, int innerWidth, int innerHeight) {
        if (outerWidth <= 0 || outerHeight <= 0) return;

        ViewTransformation viewTransformation = new ViewTransformation();
        viewTransformation.update(outerWidth, outerHeight, innerWidth, innerHeight);
        xformFullscreen = xServer.getRenderer().isFullscreen();
        viewTransformation.makeInputTransform(xform, xformFullscreen);
        xformOuterWidth = outerWidth;
        xformOuterHeight = outerHeight;
    }

    /**
     * The renderer can switch fitted/fullscreen mode without resizing this overlay.
     * Keep touch and mouse coordinates on the exact same transform as the GL surface.
     */
    private void refreshXform() {
        int width = getWidth();
        int height = getHeight();
        if (width <= 0 || height <= 0) {
            android.util.DisplayMetrics metrics = getResources().getDisplayMetrics();
            width = metrics.widthPixels;
            height = metrics.heightPixels;
        }
        boolean fullscreen = xServer.getRenderer().isFullscreen();
        if (width != xformOuterWidth || height != xformOuterHeight || fullscreen != xformFullscreen) {
            updateXform(width, height, xServer.screenInfo.width, xServer.screenInfo.height);
        }
    }

    private class Finger {
        private int x;
        private int y;
        private final int startX;
        private final int startY;
        private int lastX;
        private int lastY;
        private final long touchTime;

        public Finger(float x, float y) {
            float[] transformedPoint = XForm.transformPoint(xform, x, y);
            this.x = this.startX = this.lastX = (int)transformedPoint[0];
            this.y = this.startY = this.lastY = (int)transformedPoint[1];
            touchTime = System.currentTimeMillis();
        }

        public void update(float x, float y) {
            lastX = this.x;
            lastY = this.y;
            float[] transformedPoint = XForm.transformPoint(xform, x, y);
            this.x = (int)transformedPoint[0];
            this.y = (int)transformedPoint[1];
        }

        private int deltaX() {
            float dx = (x - lastX) * sensitivity;
            if (Math.abs(dx) > CURSOR_ACCELERATION_THRESHOLD) dx *= CURSOR_ACCELERATION;
            return Mathf.roundPoint(dx);
        }

        private int deltaY() {
            float dy = (y - lastY) * sensitivity;
            if (Math.abs(dy) > CURSOR_ACCELERATION_THRESHOLD) dy *= CURSOR_ACCELERATION;
            return Mathf.roundPoint(dy);
        }

        private boolean isTap() {
            return (System.currentTimeMillis() - touchTime) < MAX_TAP_MILLISECONDS && travelDistance() < MAX_TAP_TRAVEL_DISTANCE;
        }

        private float travelDistance() {
            return (float)Math.hypot(x - startX, y - startY);
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        refreshXform();
        int actionIndex = event.getActionIndex();
        int pointerId = event.getPointerId(actionIndex);
        int actionMasked = event.getActionMasked();
        if (pointerId >= MAX_FINGERS) return true;

        switch (actionMasked) {
            case MotionEvent.ACTION_DOWN:
            case MotionEvent.ACTION_POINTER_DOWN:
                if (event.isFromSource(InputDevice.SOURCE_MOUSE)) {
                    // panvk: not every mouse source sends ACTION_BUTTON_PRESS (adb `input mouse`, some injectors);
                    // press here too. Pointer.setButton ignores the duplicate when BUTTON_PRESS follows.
                    injectMouseMove(event.getX(), event.getY());
                    useNativeMouseCursor();
                    int bs = event.getButtonState();
                    xServer.injectPointerButtonPress((bs & MotionEvent.BUTTON_SECONDARY) != 0 ? Pointer.Button.BUTTON_RIGHT : Pointer.Button.BUTTON_LEFT);
                    return true;
                }
                scrollAccumY = 0;
                scrolling = false;
                fingers[pointerId] = new Finger(event.getX(actionIndex), event.getY(actionIndex));
                numFingers++;
                Finger finger = fingers[pointerId];
                if (absoluteTouchMode && numFingers == 1 && !isPointerCaptured()) movePointerToTouch(finger);
                XLog.log("touchpad down raw=" + event.getX(actionIndex) + "," + event.getY(actionIndex) +
                    " mapped=" + finger.x + "," + finger.y + " pointer=" + xServer.pointer.getX() + "," +
                    xServer.pointer.getY() + " view=" + getWidth() + "x" + getHeight() +
                    " xform=" + java.util.Arrays.toString(xform) + " fullscreen=" + xformFullscreen +
                    " captured=" + isPointerCaptured());
                break;
            case MotionEvent.ACTION_MOVE:
                if (event.isFromSource(InputDevice.SOURCE_MOUSE)) {
                    injectMouseMove(event.getX(), event.getY());
                    useNativeMouseCursor();
                }
                else {
                    for (byte i = 0; i < MAX_FINGERS; i++) {
                        if (fingers[i] != null) {
                            int pointerIndex = event.findPointerIndex(i);
                            if (pointerIndex >= 0) {
                                fingers[i].update(event.getX(pointerIndex), event.getY(pointerIndex));
                                handleFingerMove(fingers[i]);
                            }
                            else {
                                handleFingerUp(fingers[i]);
                                fingers[i] = null;
                                numFingers--;
                            }
                        }
                    }
                }
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_POINTER_UP:
                if (event.isFromSource(InputDevice.SOURCE_MOUSE)) {
                    xServer.injectPointerButtonRelease(Pointer.Button.BUTTON_LEFT);
                    xServer.injectPointerButtonRelease(Pointer.Button.BUTTON_RIGHT);
                    return true;
                }
                if (fingers[pointerId] != null) {
                    fingers[pointerId].update(event.getX(actionIndex), event.getY(actionIndex));
                    if (absoluteTouchMode && numFingers == 1 && !isPointerCaptured()) movePointerToTouch(fingers[pointerId]);
                    XLog.log("touchpad up raw=" + event.getX(actionIndex) + "," + event.getY(actionIndex) +
                        " mapped=" + fingers[pointerId].x + "," + fingers[pointerId].y +
                        " pointer=" + xServer.pointer.getX() + "," + xServer.pointer.getY() +
                        " travel=" + fingers[pointerId].travelDistance() + " ageMs=" + (System.currentTimeMillis() - fingers[pointerId].touchTime) +
                        " heldPointers=" + numFingers);
                    handleFingerUp(fingers[pointerId]);
                    fingers[pointerId] = null;
                    numFingers--;
                }
                break;
            case MotionEvent.ACTION_CANCEL:
                for (byte i = 0; i < MAX_FINGERS; i++) fingers[i] = null;
                numFingers = 0;
                break;
        }

        return true;
    }

    private void handleFingerUp(Finger finger1) {
        switch (numFingers) {
            case 1:
                if (finger1.isTap()) pressPointerButtonLeft(finger1);
                break;
            case 2:
                Finger finger2 = findSecondFinger(finger1);
                if (finger2 != null && finger1.isTap()) pressPointerButtonRight(finger1);
                break;
            case 4:
                if (fourFingersTapCallback != null) {
                    for (byte i = 0; i < 4; i++) {
                        if (fingers[i] != null && !fingers[i].isTap()) return;
                    }
                    fourFingersTapCallback.run();
                }
                break;
        }

        releasePointerButtonLeft(finger1);
        releasePointerButtonRight(finger1);
    }

    private void handleFingerMove(Finger finger1) {
        boolean skipPointerMove = false;

        Finger finger2 = numFingers == 2 ? findSecondFinger(finger1) : null;
        if (finger2 != null) {
            final float resolutionScale = 1000.0f / Math.min(xServer.screenInfo.width, xServer.screenInfo.height);
            float currDistance = (float)Math.hypot(finger1.x - finger2.x, finger1.y - finger2.y) * resolutionScale;

            if (currDistance < MAX_TWO_FINGERS_SCROLL_DISTANCE) {
                scrollAccumY += ((finger1.y + finger2.y) * 0.5f) - (finger1.lastY + finger2.lastY) * 0.5f;

                if (scrollAccumY < -100) {
                    xServer.injectPointerButtonPress(Pointer.Button.BUTTON_SCROLL_DOWN);
                    xServer.injectPointerButtonRelease(Pointer.Button.BUTTON_SCROLL_DOWN);
                    scrollAccumY = 0;
                }
                else if (scrollAccumY > 100) {
                    xServer.injectPointerButtonPress(Pointer.Button.BUTTON_SCROLL_UP);
                    xServer.injectPointerButtonRelease(Pointer.Button.BUTTON_SCROLL_UP);
                    scrollAccumY = 0;
                }
                scrolling = true;
            }
            else if (currDistance >= MAX_TWO_FINGERS_SCROLL_DISTANCE && !xServer.pointer.isButtonPressed(Pointer.Button.BUTTON_LEFT) &&
                     finger2.travelDistance() < MAX_TAP_TRAVEL_DISTANCE) {
                pressPointerButtonLeft(finger1);
                skipPointerMove = true;
            }
        }

        if (!scrolling && numFingers <= 2 && !skipPointerMove) {
            if (absoluteTouchMode && numFingers == 1 && !isPointerCaptured()) {
                // Touchscreen semantics: keep the cursor under the finger, not at a
                // trackpad-relative offset from wherever the pointer happened to start.
                movePointerToTouch(finger1);
            }
            else {
                int dx = finger1.deltaX();
                int dy = finger1.deltaY();

                if (xServer.isRelativeMouseMovement()) {
                    WinHandler winHandler = xServer.getWinHandler();
                    winHandler.mouseEvent(MouseEventFlags.MOVE, dx, dy, 0);
                }
                else xServer.injectPointerMoveDelta(dx, dy);
            }
        }
    }

    // A recent client WarpPointer means the game is holding/recentering the cursor (mouse-look).
    // Outside that mode, touchscreen coordinates are absolute rather than trackpad-relative.
    private boolean isPointerCaptured() {
        return xServer.isRelativeMouseMovement() ||
            android.os.SystemClock.uptimeMillis() - xServer.lastWarpMs < 300;
    }

    private void movePointerToTouch(Finger finger) {
        int x = Mathf.clamp(finger.x, 0, xServer.screenInfo.width - 1);
        int y = Mathf.clamp(finger.y, 0, xServer.screenInfo.height - 1);
        xServer.injectPointerMove(x, y);
        XLog.log("touchscreen absolute pointer=" + x + "," + y +
            " captured=" + isPointerCaptured());
    }

    private Finger findSecondFinger(Finger finger) {
        for (byte i = 0; i < MAX_FINGERS; i++) {
            if (fingers[i] != null && fingers[i] != finger) return fingers[i];
        }
        return null;
    }

    private void pressPointerButtonLeft(Finger finger) {
        if (pointerButtonLeftEnabled && !xServer.pointer.isButtonPressed(Pointer.Button.BUTTON_LEFT)) {
            xServer.injectPointerButtonPress(Pointer.Button.BUTTON_LEFT);
            fingerPointerButtonLeft = finger;
        }
    }

    private void pressPointerButtonRight(Finger finger) {
        if (pointerButtonRightEnabled && !xServer.pointer.isButtonPressed(Pointer.Button.BUTTON_RIGHT)) {
            xServer.injectPointerButtonPress(Pointer.Button.BUTTON_RIGHT);
            fingerPointerButtonRight = finger;
        }
    }

    private void releasePointerButtonLeft(final Finger finger) {
        if (pointerButtonLeftEnabled && finger == fingerPointerButtonLeft && xServer.pointer.isButtonPressed(Pointer.Button.BUTTON_LEFT)) {
            postDelayed(() -> {
                xServer.injectPointerButtonRelease(Pointer.Button.BUTTON_LEFT);
                fingerPointerButtonLeft = null;
            }, 30);
        }
    }

    private void releasePointerButtonRight(final Finger finger) {
        if (pointerButtonRightEnabled && finger == fingerPointerButtonRight && xServer.pointer.isButtonPressed(Pointer.Button.BUTTON_RIGHT)) {
            postDelayed(() -> {
                xServer.injectPointerButtonRelease(Pointer.Button.BUTTON_RIGHT);
                fingerPointerButtonRight = null;
            }, 30);
        }
    }

    /** Changes the touchscreen behavior live; the caller persists the global preference. */
    public void setTouchMode(String mode) {
        absoluteTouchMode = "absolute".equals(mode);
    }

    public boolean isAbsoluteTouchMode() {
        return absoluteTouchMode;
    }

    public void setSensitivity(float sensitivity) {
        this.sensitivity = sensitivity;
    }

    public boolean isPointerButtonLeftEnabled() {
        return pointerButtonLeftEnabled;
    }

    public void setPointerButtonLeftEnabled(boolean pointerButtonLeftEnabled) {
        this.pointerButtonLeftEnabled = pointerButtonLeftEnabled;
    }

    public boolean isPointerButtonRightEnabled() {
        return pointerButtonRightEnabled;
    }

    public void setPointerButtonRightEnabled(boolean pointerButtonRightEnabled) {
        this.pointerButtonRightEnabled = pointerButtonRightEnabled;
    }

    public void setFourFingersTapCallback(Runnable fourFingersTapCallback) {
        this.fourFingersTapCallback = fourFingersTapCallback;
    }

    // panvk: an absolute mouse (scrcpy, USB/BT mouse) normally sets the X pointer position. While the game holds the
    // cursor (it warps it back every frame for mouse look) absolute positions would snap the view around, so the
    // movement is sent as a delta from the previous mouse position instead.
    private float lastMouseX = Float.NaN, lastMouseY = Float.NaN;

    private void injectMouseMove(float ex, float ey) {
        float[] p = XForm.transformPoint(xform, ex, ey);
        boolean held = android.os.SystemClock.uptimeMillis() - xServer.lastWarpMs < 300;
        if (held && !Float.isNaN(lastMouseX)) {
            int dx = Math.round(p[0] - lastMouseX), dy = Math.round(p[1] - lastMouseY);
            if (dx == 0 && dy == 0) return;
            xServer.injectPointerMoveDelta(dx, dy);
            lastMouseX += dx; lastMouseY += dy;
        }
        else {
            xServer.injectPointerMove((int)p[0], (int)p[1]);
            lastMouseX = p[0]; lastMouseY = p[1];
        }
    }

    public boolean onExternalMouseEvent(MotionEvent event) {
        boolean handled = false;
        if (event.isFromSource(InputDevice.SOURCE_MOUSE)) {
            refreshXform();
            int actionButton = event.getActionButton();
            switch (event.getAction()) {
                case MotionEvent.ACTION_BUTTON_PRESS:
                    useNativeMouseCursor();
                    XLog.log("external-mouse down raw=" + event.getX() + "," + event.getY() +
                        " actionButton=" + actionButton + " pointer=" + xServer.pointer.getX() + "," + xServer.pointer.getY());
                    if (actionButton == MotionEvent.BUTTON_PRIMARY) {
                        xServer.injectPointerButtonPress(Pointer.Button.BUTTON_LEFT);
                    }
                    else if (actionButton == MotionEvent.BUTTON_SECONDARY) {
                        xServer.injectPointerButtonPress(Pointer.Button.BUTTON_RIGHT);
                    }
                    handled = true;
                    break;
                case MotionEvent.ACTION_BUTTON_RELEASE:
                    useNativeMouseCursor();
                    if (actionButton == MotionEvent.BUTTON_PRIMARY) {
                        xServer.injectPointerButtonRelease(Pointer.Button.BUTTON_LEFT);
                    }
                    else if (actionButton == MotionEvent.BUTTON_SECONDARY) {
                        xServer.injectPointerButtonRelease(Pointer.Button.BUTTON_RIGHT);
                    }
                    handled = true;
                    break;
                case MotionEvent.ACTION_HOVER_MOVE:
                    injectMouseMove(event.getX(), event.getY());
                    useNativeMouseCursor();
                    handled = true;
                    break;
                case MotionEvent.ACTION_SCROLL:
                    useNativeMouseCursor();
                    float scrollY = event.getAxisValue(MotionEvent.AXIS_VSCROLL);
                    if (scrollY <= -1.0f) {
                        xServer.injectPointerButtonPress(Pointer.Button.BUTTON_SCROLL_DOWN);
                        xServer.injectPointerButtonRelease(Pointer.Button.BUTTON_SCROLL_DOWN);
                    }
                    else if (scrollY >= 1.0f) {
                        xServer.injectPointerButtonPress(Pointer.Button.BUTTON_SCROLL_UP);
                        xServer.injectPointerButtonRelease(Pointer.Button.BUTTON_SCROLL_UP);
                    }
                    handled = true;
                    break;
            }
        }
        return handled;
    }

    public float[] computeDeltaPoint(float lastX, float lastY, float x, float y) {
        refreshXform();
        final float[] result = {0, 0};

        XForm.transformPoint(xform, lastX, lastY, result);
        lastX = result[0];
        lastY = result[1];

        XForm.transformPoint(xform, x, y, result);
        x = result[0];
        y = result[1];

        result[0] = x - lastX;
        result[1] = y - lastY;
        return result;
    }


    /** Hide Android's stock arrow at startup; the GL cursor remains available for touch input. */
    public void initializePointerIcon() {
        applyPointerIcon(hiddenPointerIcon);
    }

    /** A finger gesture switches back to the software cursor used by absolute/trackpad touch. */
    public void useTouchCursor() {
        if (!nativeMouseCursorActive) return;
        nativeMouseCursorActive = false;
        nativeCursorCacheReady = false;
        cachedNativeCursor = null;
        cachedNativePointerIcon = null;
        applyPointerIcon(hiddenPointerIcon);
        if (xServer.getRenderer() != null) xServer.getRenderer().setCursorVisible(true);
    }

    /** Called for physical mouse movement and X11 cursor-shape changes. */
    public void refreshNativePointerIcon() {
        if (!nativeMouseCursorActive) return;

        Window pointWindow = xServer.inputDeviceManager.getPointWindow();
        Cursor cursor = pointWindow != null ? pointWindow.attributes.getCursor() : null;
        if (nativeCursorCacheReady && cachedNativeCursor == cursor) return;

        PointerIcon icon = hiddenPointerIcon;
        if (cursor == null) {
            icon = getRootPointerIcon();
        }
        else if (cursor.isVisible()) {
            try {
                Bitmap bitmap;
                synchronized (cursor.cursorImage.renderLock) {
                    bitmap = new Pixmap(cursor.cursorImage).toBitmap(null);
                }
                float hotSpotX = Math.max(0, Math.min(cursor.hotSpotX, bitmap.getWidth() - 1));
                float hotSpotY = Math.max(0, Math.min(cursor.hotSpotY, bitmap.getHeight() - 1));
                icon = PointerIcon.create(bitmap, hotSpotX, hotSpotY);
            }
            catch (Exception e) {
                XLog.log("native cursor conversion failed: " + e.getClass().getSimpleName());
                icon = getRootPointerIcon();
            }
        }

        cachedNativeCursor = cursor;
        cachedNativePointerIcon = icon;
        nativeCursorCacheReady = true;
        applyPointerIcon(icon);
        if (xServer.getRenderer() != null) xServer.getRenderer().setCursorVisible(false);
    }

    private void useNativeMouseCursor() {
        nativeMouseCursorActive = true;
        refreshNativePointerIcon();
    }

    private PointerIcon getRootPointerIcon() {
        if (rootPointerIcon == null) {
            try {
                BitmapFactory.Options options = new BitmapFactory.Options();
                options.inScaled = false;
                Bitmap bitmap = BitmapFactory.decodeResource(getResources(), R.drawable.cursor, options);
                rootPointerIcon = bitmap != null
                    ? PointerIcon.create(bitmap, 0.0f, 0.0f)
                    : hiddenPointerIcon;
            }
            catch (Exception e) {
                rootPointerIcon = hiddenPointerIcon;
            }
        }
        return rootPointerIcon;
    }

    /**
     * Apply the pointer to this view, its ancestors, and the gamepad overlay sibling.
     * Android hit-tests the topmost sibling for mouse hover, so updating only this
     * touchpad would allow the system arrow to reappear over the controls.
     */
    public void setPointerIconTarget(View target) {
        pointerIconTarget = target;
        if (target != null) {
            PointerIcon icon = nativeMouseCursorActive && cachedNativePointerIcon != null
                ? cachedNativePointerIcon : hiddenPointerIcon;
            target.setPointerIcon(icon);
        }
    }

    private void applyPointerIcon(PointerIcon icon) {
        View current = this;
        while (current != null) {
            current.setPointerIcon(icon);
            ViewParent parent = current.getParent();
            current = parent instanceof View ? (View)parent : null;
        }
        if (pointerIconTarget != null) pointerIconTarget.setPointerIcon(icon);
    }

    private StateListDrawable createTransparentBg() {
        StateListDrawable stateListDrawable = new StateListDrawable();

        ColorDrawable focusedDrawable = new ColorDrawable(Color.TRANSPARENT);
        ColorDrawable defaultDrawable = new ColorDrawable(Color.TRANSPARENT);

        stateListDrawable.addState(new int[]{android.R.attr.state_focused}, focusedDrawable);
        stateListDrawable.addState(new int[]{}, defaultDrawable);

        return stateListDrawable;
    }
}
