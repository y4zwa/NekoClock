package dev.yazwa.nekoclock;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.util.TypedValue;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.animation.DecelerateInterpolator;

/** Horizontal theme picker: centered selected item, clipped neighbours at both edges. */
final class ThemeCarouselView extends View {
    interface OnThemeSelectedListener {
        void onThemeSelected(int index);
    }

    private static final int C_PRIMARY = 0xFFD0BCFF;
    private static final int C_NEIGHBOR = 0x99CAC4D0;

    private final String[] labels;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float neighborSize;
    private final float selectedSize;
    private final float gap;
    private final int touchSlop;
    private final int minFlingVelocity;

    private int selectedIndex;
    private float position;
    private OnThemeSelectedListener listener;
    private ValueAnimator animator;
    private VelocityTracker velocityTracker;

    private float downX;
    private float downY;
    private float lastX;
    private boolean tracking;
    private boolean horizontalDrag;

    ThemeCarouselView(Context c, String[] labels, int selectedIndex) {
        super(c);
        this.labels = labels;
        this.selectedIndex = clamp(selectedIndex);
        this.position = this.selectedIndex;
        float scaledDensity = c.getResources().getDisplayMetrics().scaledDensity;
        neighborSize = 15f * scaledDensity;
        selectedSize = 18f * scaledDensity;
        gap = Math.max(1f, 4f * c.getResources().getDisplayMetrics().density);
        touchSlop = ViewConfiguration.get(c).getScaledTouchSlop();
        minFlingVelocity = ViewConfiguration.get(c).getScaledMinimumFlingVelocity();
        paint.setTypeface(c.getResources().getFont(R.font.nunito_medium));
        paint.setTextAlign(Paint.Align.CENTER);
        setClickable(true);
        setFocusable(true);
    }

    void setOnThemeSelectedListener(OnThemeSelectedListener listener) {
        this.listener = listener;
    }

    int getSelectedIndex() {
        return selectedIndex;
    }

    private int clamp(int index) {
        if (labels.length == 0) return 0;
        return Math.max(0, Math.min(labels.length - 1, index));
    }

    private float slotWidth() {
        return Math.max(1f, getWidth() / 2f + gap);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (labels.length == 0 || getWidth() == 0) return;
        float centerX = getWidth() / 2f;
        float centerY = getHeight() / 2f;
        float slot = slotWidth();
        for (int i = 0; i < labels.length; i++) {
            float itemX = centerX + (i - position) * slot;
            float t = Math.min(1f, Math.abs(i - position));
            paint.setTextSize(neighborSize + (selectedSize - neighborSize) * (1f - t));
            paint.setColor(blend(C_NEIGHBOR, C_PRIMARY, 1f - t));
            Paint.FontMetrics fm = paint.getFontMetrics();
            float baseline = centerY - (fm.ascent + fm.descent) / 2f;
            canvas.drawText(labels[i], itemX, baseline, paint);
        }
    }

    private static int blend(int from, int to, float t) {
        float k = Math.max(0f, Math.min(1f, t));
        int aa = from >>> 24, ar = (from >> 16) & 0xFF, ag = (from >> 8) & 0xFF, ab = from & 0xFF;
        int ba = to >>> 24, br = (to >> 16) & 0xFF, bg = (to >> 8) & 0xFF, bb = to & 0xFF;
        int a = (int) (aa + (ba - aa) * k);
        int r = (int) (ar + (br - ar) * k);
        int g = (int) (ag + (bg - ag) * k);
        int b = (int) (ab + (bb - ab) * k);
        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                if (animator != null) {
                    animator.cancel();
                    animator = null;
                }
                downX = lastX = e.getX();
                downY = e.getY();
                tracking = true;
                horizontalDrag = false;
                if (velocityTracker == null) velocityTracker = VelocityTracker.obtain();
                else velocityTracker.clear();
                velocityTracker.addMovement(e);
                return true;

            case MotionEvent.ACTION_MOVE:
                if (!tracking) return false;
                float x = e.getX();
                float y = e.getY();
                if (velocityTracker != null) velocityTracker.addMovement(e);
                float dx = x - downX;
                float dy = y - downY;
                if (!horizontalDrag) {
                    if (Math.abs(dx) > touchSlop && Math.abs(dx) > Math.abs(dy)) {
                        horizontalDrag = true;
                        if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                    }
                }
                if (horizontalDrag) {
                    position += (lastX - x) / slotWidth();
                    position = Math.max(0f, Math.min(labels.length - 1, position));
                    lastX = x;
                    invalidate();
                }
                return true;

            case MotionEvent.ACTION_UP:
                if (!tracking) return false;
                tracking = false;
                if (velocityTracker != null) {
                    velocityTracker.addMovement(e);
                    velocityTracker.computeCurrentVelocity(1000);
                    float vx = velocityTracker.getXVelocity();
                    velocityTracker.recycle();
                    velocityTracker = null;
                    if (horizontalDrag) {
                        float predicted = Math.abs(vx) < minFlingVelocity
                                ? position : position - vx * 0.16f / slotWidth();
                        animateTo(clamp(Math.round(predicted)));
                    } else {
                        performClick();
                        int tapped = Math.round(position + (e.getX() - getWidth() / 2f) / slotWidth());
                        animateTo(clamp(tapped));
                    }
                }
                horizontalDrag = false;
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(false);
                return true;

            case MotionEvent.ACTION_CANCEL:
                tracking = false;
                horizontalDrag = false;
                if (velocityTracker != null) {
                    velocityTracker.recycle();
                    velocityTracker = null;
                }
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(false);
                animateTo(clamp(Math.round(position)));
                return true;
        }
        return super.onTouchEvent(e);
    }

    @Override
    public boolean performClick() {
        return super.performClick();
    }

    private void animateTo(final int target) {
        if (animator != null) {
            animator.cancel();
            animator = null;
        }
        final float from = position;
        final float to = target;
        if (Math.abs(from - to) < 0.001f) {
            position = to;
            invalidate();
            if (target != selectedIndex) {
                selectedIndex = target;
                if (listener != null) listener.onThemeSelected(target);
            }
            return;
        }
        animator = ValueAnimator.ofFloat(from, to);
        long duration = Math.min(320L, Math.max(160L, (long) (Math.abs(to - from) * 220f)));
        animator.setDuration(duration);
        animator.setInterpolator(new DecelerateInterpolator(1.8f));
        animator.addUpdateListener(a -> {
            position = (Float) a.getAnimatedValue();
            invalidate();
        });
        animator.addListener(new AnimatorListenerAdapter() {
            private boolean cancelled;

            @Override
            public void onAnimationCancel(Animator animation) {
                cancelled = true;
            }

            @Override
            public void onAnimationEnd(Animator animation) {
                if (cancelled) return;
                animator = null;
                position = to;
                invalidate();
                if (target != selectedIndex) {
                    selectedIndex = target;
                    if (listener != null) listener.onThemeSelected(target);
                }
            }
        });
        animator.start();
    }
}
