package com.infesto.drain.video;

import android.annotation.SuppressLint;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.View;

/** The touches on a video: a tap, a double tap on its left or right half, which more taps can follow, and swiping sideways to seek. */
public final class VideoGestures extends GestureDetector.SimpleOnGestureListener implements View.OnTouchListener {

	public interface Listener {
		/** A double tap, or one more tap after it: a step to its side. The total is that of all steps, negative if backward. */
		void onMultiTap(boolean forward, int total);

		/** How far the current swipe seeks by now (ms). */
		void onSwipe(long offset);

		/** The finger was lifted; or the system took over the touch, and it shouldn't seek. */
		void onSwipeEnd(boolean seek);
	}

	// Seeks SCALE * (e^(distance / GROWTH) - 1): 0.1 s per dp at first, 15 s after 100 dp, 2 min after 300 dp
	private static final double SCALE = 12_000;
	private static final double GROWTH = 120;
	/** A finger that hasn't moved for this long (ms) has stopped. */
	private static final int STOPPED_AFTER = 150;

	/** A tap this soon (ms) after a double tap goes on with it. */
	public static final int TAP_TIME = 800;

	private final View view;
	private final Listener listener;
	private final GestureDetector detector;
	private final float density;

	private long lastTap = -TAP_TIME;
	private int steps;

	private boolean swiping;
	private float lastX;
	private long lastTime;
	/** Moved in one go (dp, negative to the left): since the finger was put down, stopped or turned around. */
	private double run;
	/** What was seeked before that (ms). */
	private double before;

	public VideoGestures(View view, Listener listener) {
		this.view = view;
		this.listener = listener;
		density = view.getResources().getDisplayMetrics().density;
		detector = new GestureDetector(view.getContext(), this);
		// It would keep a finger that rested first from swiping
		detector.setIsLongpressEnabled(false);
	}

	@Override
	@SuppressLint("ClickableViewAccessibility") // onSingleTapConfirmed does the click
	public boolean onTouch(View touched, MotionEvent event) {
		detector.onTouchEvent(event);
		int action = event.getActionMasked();
		if (swiping && (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL)) {
			swiping = false;
			listener.onSwipeEnd(action == MotionEvent.ACTION_UP);
		}
		return true;
	}

	@Override
	public boolean onSingleTapConfirmed(MotionEvent event) {
		return follows(event) || view.performClick();
	}

	/** Whether the touch goes on with a double tap. */
	private boolean follows(MotionEvent event) {
		return event.getDownTime() - lastTap < TAP_TIME;
	}

	@Override
	public boolean onSingleTapUp(MotionEvent event) {
		if (follows(event)) multiTap(event);
		return true;
	}

	@Override
	public boolean onDoubleTap(MotionEvent event) {
		multiTap(event);
		return true;
	}

	private void multiTap(MotionEvent event) {
		boolean forward = event.getX() > view.getWidth() / 2f;
		steps = (follows(event) ? steps : 0) + (forward ? 1 : -1);
		lastTap = event.getEventTime();
		listener.onMultiTap(forward, steps);
	}

	@Override
	public boolean onScroll(MotionEvent down, MotionEvent event, float distanceX, float distanceY) {
		if (!swiping) {
			if (Math.abs(distanceX) <= Math.abs(distanceY)) return false;
			swiping = true;
			run = before = 0;
			lastX = event.getX();
			lastTime = event.getEventTime();
		}
		double moved = (event.getX() - lastX) / density;
		// A resting finger trembles
		if (Math.abs(moved) >= 1) {
			if (event.getEventTime() - lastTime > STOPPED_AFTER || moved * run < 0) {
				before += offset(run);
				run = 0;
			}
			run += moved;
			lastX = event.getX();
			lastTime = event.getEventTime();
		}
		listener.onSwipe(Math.round(before + offset(run)));
		return true;
	}

	private static double offset(double run) {
		return Math.signum(run) * SCALE * Math.expm1(Math.abs(run) / GROWTH);
	}
}
