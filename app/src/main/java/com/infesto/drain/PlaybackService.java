package com.infesto.drain;

import android.annotation.SuppressLint;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.drawable.Icon;
import android.media.MediaMetadata;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.os.IBinder;

/**
 * Keeps the app alive while music plays, and connects the {@link Player} to the system: the media
 * notification, lock screen, headset buttons, watches, cars, ...
 */
public final class PlaybackService extends Service {
	private static final String CHANNEL = "playback";
	private static final int NOTIFICATION = 1;

	// The notification's buttons. From Android 13 the system draws its own, using the session
	private static final String PREVIOUS = "previous";
	private static final String TOGGLE = "toggle";
	private static final String NEXT = "next";
	private static final String CLOSE = "close";

	static boolean foreground;

	private Player player;
	private MediaSession session;
	private NotificationManager notifications;
	private final Runnable listener = this::update;

	/** What the session currently shows, to only send the album art again when it changed. */
	private String shownPath;
	private Track shownTrack;
	private int shownDuration;

	@Override
	public void onCreate() {
		player = Player.get(this);
		notifications = getSystemService(NotificationManager.class);
		notifications.createNotificationChannel(new NotificationChannel(CHANNEL, "Playback", NotificationManager.IMPORTANCE_LOW));
		session = new MediaSession(this, "Drain");
		session.setSessionActivity(openPlayer());
		session.setCallback(new MediaSession.Callback() {
			@Override
			public void onPlay() {
				player.play();
			}

			@Override
			public void onPause() {
				player.pause();
			}

			@Override
			public void onStop() {
				player.pause();
			}

			@Override
			public void onSkipToNext() {
				player.skipNext();
			}

			@Override
			public void onSkipToPrevious() {
				player.skipPrevious();
			}

			@Override
			public void onSeekTo(long position) {
				player.seek((int) position);
			}
		});
		session.setActive(true);
		player.addListener(listener);
	}

	@Override
	public int onStartCommand(Intent intent, int flags, int startId) {
		String action = intent == null ? null : intent.getAction();
		if (action == null) {
			// Started by the player, which requires going to the foreground, even if it's paused again by now
			enterForeground();
			update();
		} else {
			switch (action) {
				case PREVIOUS -> player.skipPrevious();
				case TOGGLE -> player.toggle();
				case NEXT -> player.skipNext();
				case CLOSE -> stopSelf();
			}
		}
		return START_NOT_STICKY;
	}

	/** The app was swiped away from the recent apps: music goes on, but a paused player closes. */
	@Override
	public void onTaskRemoved(Intent rootIntent) {
		player.save();
		if (!player.isActive()) stopSelf();
	}

	@Override
	public void onDestroy() {
		player.removeListener(listener);
		player.release();
		session.release();
		foreground = false;
		notifications.cancel(NOTIFICATION);
	}

	@Override
	public IBinder onBind(Intent intent) {
		return null;
	}

	private void enterForeground() {
		startForeground(NOTIFICATION, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
		foreground = true;
	}

	/** Shows the player's state in the session and notification. */
	@SuppressLint("NotificationPermission") // media session notifications don't need it
	private void update() {
		updateSession();
		if (player.isActive() && !foreground) {
			enterForeground();
		} else {
			// Paused: the notification stays but can be swiped away, which closes the service
			if (!player.isActive() && foreground) {
				stopForeground(STOP_FOREGROUND_DETACH);
				foreground = false;
			}
			notifications.notify(NOTIFICATION, notification());
		}
	}

	private void updateSession() {
		String path = player.path();
		Track track = player.track();
		int duration = player.duration();
		if (path != null && (!path.equals(shownPath) || track != shownTrack || duration != shownDuration)) {
			shownPath = path;
			shownTrack = track;
			shownDuration = duration;
			MediaMetadata.Builder metadata = new MediaMetadata.Builder()
				.putString(MediaMetadata.METADATA_KEY_TITLE, title())
				.putLong(MediaMetadata.METADATA_KEY_DURATION, duration);
			if (track != null) {
				metadata.putString(MediaMetadata.METADATA_KEY_ARTIST, track.artist)
					.putString(MediaMetadata.METADATA_KEY_ALBUM, track.album);
				if (track.art != null) metadata.putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, track.art);
			}
			session.setMetadata(metadata.build());
		}
		session.setPlaybackState(new PlaybackState.Builder()
			.setActions(PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE | PlaybackState.ACTION_PLAY_PAUSE | PlaybackState.ACTION_STOP |
				PlaybackState.ACTION_SKIP_TO_NEXT | PlaybackState.ACTION_SKIP_TO_PREVIOUS | PlaybackState.ACTION_SEEK_TO)
			.setState(player.isPlaying() ? PlaybackState.STATE_PLAYING : PlaybackState.STATE_PAUSED, player.position(), 1)
			.build());
	}

	private String title() {
		Track track = player.track();
		String path = player.path();
		return track != null ? track.title : path != null ? AudioFiles.title(path) : "";
	}

	private Notification notification() {
		Track track = player.track();
		return new Notification.Builder(this, CHANNEL)
			.setSmallIcon(R.drawable.ic_note)
			.setContentTitle(title())
			.setContentText(track == null ? "" : track.artist)
			.setLargeIcon(track == null ? null : track.art)
			.setContentIntent(openPlayer())
			.setDeleteIntent(command(CLOSE))
			.setVisibility(Notification.VISIBILITY_PUBLIC)
			.setShowWhen(false)
			.addAction(action(R.drawable.ic_previous, "Previous", PREVIOUS))
			.addAction(player.isPlaying() ? action(R.drawable.ic_pause, "Pause", TOGGLE) : action(R.drawable.ic_play, "Play", TOGGLE))
			.addAction(action(R.drawable.ic_next, "Next", NEXT))
			.setStyle(new Notification.MediaStyle().setMediaSession(session.getSessionToken()).setShowActionsInCompactView(0, 1, 2))
			.build();
	}

	private Notification.Action action(int icon, String label, String command) {
		return new Notification.Action.Builder(Icon.createWithResource(this, icon), label, command(command)).build();
	}

	private PendingIntent command(String action) {
		return PendingIntent.getService(this, 0, new Intent(this, PlaybackService.class).setAction(action), PendingIntent.FLAG_IMMUTABLE);
	}

	private PendingIntent openPlayer() {
		Intent intent = new Intent(this, PlayerActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
		return PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE);
	}
}
