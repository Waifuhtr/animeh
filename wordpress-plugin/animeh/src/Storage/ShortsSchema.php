<?php
/**
 * AnimehTok's tables.
 *
 * Its own schema rather than more columns on the catalog, because a short is
 * not a work and must never be counted as one. A chapter could be an episode
 * row and that bought the manga reader the library, history and progress for
 * free — but it also quietly inflated every "watched" number until each query
 * learned to say `kind`. Shorts are the same trade offered again, and the
 * answer this time is no: nothing here joins `animeh_history`, nothing here
 * awards a point, and nothing here appears in a leaderboard.
 *
 * @package Animeh
 */

declare( strict_types = 1 );

namespace Animeh\Storage;

/**
 * Creates and upgrades the AnimehTok tables.
 */
final class ShortsSchema {

	/**
	 * Bumped whenever a table definition changes.
	 */
	public const VERSION = '4';

	/**
	 * Option holding the installed version.
	 */
	private const VERSION_OPTION = 'animeh_shorts_version';

	/**
	 * One row per uploaded video.
	 */
	public static function shorts(): string {
		global $wpdb;
		return $wpdb->prefix . 'animeh_shorts';
	}

	/**
	 * Hashtags, one row per tag per video.
	 */
	public static function tags(): string {
		global $wpdb;
		return $wpdb->prefix . 'animeh_short_tags';
	}

	/**
	 * Likes on a video.
	 */
	public static function likes(): string {
		global $wpdb;
		return $wpdb->prefix . 'animeh_short_likes';
	}

	/**
	 * Saves — TikTok's "favorites", a private shelf rather than a public like.
	 */
	public static function saves(): string {
		global $wpdb;
		return $wpdb->prefix . 'animeh_short_saves';
	}

	/**
	 * Comments, and replies to them.
	 */
	public static function comments(): string {
		global $wpdb;
		return $wpdb->prefix . 'animeh_short_comments';
	}

	/**
	 * Likes on a comment.
	 */
	public static function comment_likes(): string {
		global $wpdb;
		return $wpdb->prefix . 'animeh_short_comment_likes';
	}

	/**
	 * Sounds: a video's audio, reusable by other videos.
	 */
	public static function sounds(): string {
		global $wpdb;
		return $wpdb->prefix . 'animeh_short_sounds';
	}

	/**
	 * Follows — one-directional, unlike the mutual friendship the rest of the
	 * app uses. Following somebody here is not asking to be their friend.
	 */
	public static function follows(): string {
		global $wpdb;
		return $wpdb->prefix . 'animeh_short_follows';
	}

	/**
	 * What a viewer has already been shown, so the feed does not repeat.
	 */
	public static function views(): string {
		global $wpdb;
		return $wpdb->prefix . 'animeh_short_views';
	}

	/**
	 * Notifications waiting to be delivered, one row per recipient.
	 */
	public static function notify_queue(): string {
		global $wpdb;
		return $wpdb->prefix . 'animeh_short_notify_queue';
	}

	/**
	 * Videos reshared onto a profile.
	 */
	public static function reposts(): string {
		global $wpdb;
		return $wpdb->prefix . 'animeh_short_reposts';
	}

	/**
	 * A named shelf of saved videos, private unless the owner says otherwise.
	 */
	public static function collections(): string {
		global $wpdb;
		return $wpdb->prefix . 'animeh_short_collections';
	}

	/**
	 * What is on a collection shelf.
	 */
	public static function collection_items(): string {
		global $wpdb;
		return $wpdb->prefix . 'animeh_short_collection_items';
	}

	/**
	 * An ordered list of videos, played one after another.
	 */
	public static function playlists(): string {
		global $wpdb;
		return $wpdb->prefix . 'animeh_short_playlists';
	}

	/**
	 * The videos in a playlist, with their order.
	 */
	public static function playlist_items(): string {
		global $wpdb;
		return $wpdb->prefix . 'animeh_short_playlist_items';
	}

	/**
	 * Who has blocked whom. One row is enough for both directions.
	 */
	public static function blocks(): string {
		global $wpdb;
		return $wpdb->prefix . 'animeh_short_blocks';
	}

	/**
	 * Reports waiting for a moderator, on a video, a comment or a person.
	 */
	public static function reports(): string {
		global $wpdb;
		return $wpdb->prefix . 'animeh_short_reports';
	}

	/**
	 * "@name" in a caption or a comment, resolved to an account.
	 */
	public static function mentions(): string {
		global $wpdb;
		return $wpdb->prefix . 'animeh_short_mentions';
	}

	/**
	 * A downvote on a comment. Counted, never listed.
	 */
	public static function comment_dislikes(): string {
		global $wpdb;
		return $wpdb->prefix . 'animeh_short_comment_dislikes';
	}

	/**
	 * Who looked at whose profile, one row per viewer per owner per day.
	 *
	 * Kept for the owner's "profile views" number only; the viewer is not
	 * named anywhere in the app.
	 */
	public static function profile_views(): string {
		global $wpdb;
		return $wpdb->prefix . 'animeh_short_profile_views';
	}

	/**
	 * Create or upgrade the tables.
	 */
	public static function install(): void {
		global $wpdb;

		require_once ABSPATH . 'wp-admin/includes/upgrade.php';

		$charset = $wpdb->get_charset_collate();

		// `slug` is what the storage key is built from and what a deep link
		// carries. Counters live on the row rather than being counted on every
		// read: a feed request touches twenty videos and a COUNT per video per
		// request is the query that kills the page.
		//
		// `fit_mode` is how the uploader wants their video to meet the edge of
		// the screen — 'original' to keep the whole frame, 'fill' to cover it
		// and let the sides go. It is stored rather than baked into the file so
		// the choice stays reversible: the pixels are all still there.
		$shorts = 'CREATE TABLE ' . self::shorts() . " (
			id bigint(20) unsigned NOT NULL AUTO_INCREMENT,
			user_id bigint(20) unsigned NOT NULL DEFAULT 0,
			slug varchar(191) NOT NULL DEFAULT '',
			description text NOT NULL,
			storage_key varchar(512) NOT NULL DEFAULT '',
			thumb_key varchar(512) NOT NULL DEFAULT '',
			sound_id bigint(20) unsigned NOT NULL DEFAULT 0,
			duration_ms int(10) unsigned NOT NULL DEFAULT 0,
			width smallint(5) unsigned NOT NULL DEFAULT 0,
			height smallint(5) unsigned NOT NULL DEFAULT 0,
			size_bytes bigint(20) unsigned NOT NULL DEFAULT 0,
			mime varchar(64) NOT NULL DEFAULT 'video/mp4',
			fit_mode varchar(12) NOT NULL DEFAULT 'original',
			published tinyint(1) NOT NULL DEFAULT 1,
			adult tinyint(1) NOT NULL DEFAULT 0,
			view_count bigint(20) unsigned NOT NULL DEFAULT 0,
			like_count bigint(20) unsigned NOT NULL DEFAULT 0,
			comment_count bigint(20) unsigned NOT NULL DEFAULT 0,
			save_count bigint(20) unsigned NOT NULL DEFAULT 0,
			repost_count bigint(20) unsigned NOT NULL DEFAULT 0,
			privacy varchar(12) NOT NULL DEFAULT 'everyone',
			allow_comments tinyint(1) NOT NULL DEFAULT 1,
			allow_stitch tinyint(1) NOT NULL DEFAULT 1,
			allow_download tinyint(1) NOT NULL DEFAULT 1,
			rank_score double NOT NULL DEFAULT 0,
			pinned_at datetime DEFAULT NULL,
			publish_at datetime DEFAULT NULL,
			cover_text varchar(191) NOT NULL DEFAULT '',
			stitch_of bigint(20) unsigned NOT NULL DEFAULT 0,
			created_at datetime NOT NULL DEFAULT '0000-00-00 00:00:00',
			PRIMARY KEY  (id),
			UNIQUE KEY slug (slug),
			KEY user_published (user_id,published),
			KEY sound_id (sound_id),
			KEY feed (published,created_at),
			KEY popularity (published,like_count),
			KEY rank_score_idx (published,privacy,rank_score),
			KEY schedule (published,publish_at),
			KEY stitch_of (stitch_of)
		) {$charset};";

		// The tag as typed and the tag folded for lookup. Turkish makes the
		// difference matter: "İZLE" lowercases to "i̇zle" under the default
		// rules and to "izle" under Turkish ones, and a tag page that depends
		// on which is a tag page that sometimes finds nothing.
		$tags = 'CREATE TABLE ' . self::tags() . " (
			id bigint(20) unsigned NOT NULL AUTO_INCREMENT,
			short_id bigint(20) unsigned NOT NULL DEFAULT 0,
			tag varchar(100) NOT NULL DEFAULT '',
			tag_key varchar(100) NOT NULL DEFAULT '',
			created_at datetime NOT NULL DEFAULT '0000-00-00 00:00:00',
			PRIMARY KEY  (id),
			UNIQUE KEY short_tag (short_id,tag_key),
			KEY tag_key (tag_key)
		) {$charset};";

		$likes = 'CREATE TABLE ' . self::likes() . " (
			id bigint(20) unsigned NOT NULL AUTO_INCREMENT,
			short_id bigint(20) unsigned NOT NULL DEFAULT 0,
			user_id bigint(20) unsigned NOT NULL DEFAULT 0,
			created_at datetime NOT NULL DEFAULT '0000-00-00 00:00:00',
			PRIMARY KEY  (id),
			UNIQUE KEY short_user (short_id,user_id),
			KEY user_id (user_id)
		) {$charset};";

		$saves = 'CREATE TABLE ' . self::saves() . " (
			id bigint(20) unsigned NOT NULL AUTO_INCREMENT,
			short_id bigint(20) unsigned NOT NULL DEFAULT 0,
			user_id bigint(20) unsigned NOT NULL DEFAULT 0,
			created_at datetime NOT NULL DEFAULT '0000-00-00 00:00:00',
			PRIMARY KEY  (id),
			UNIQUE KEY short_user (short_id,user_id),
			KEY user_created (user_id,created_at)
		) {$charset};";

		// `parent_id` is a reply's parent comment. One level only: a thread
		// that nests without limit is unreadable on a phone, and every app
		// this imitates flattens replies to one level for the same reason.
		$comments = 'CREATE TABLE ' . self::comments() . " (
			id bigint(20) unsigned NOT NULL AUTO_INCREMENT,
			short_id bigint(20) unsigned NOT NULL DEFAULT 0,
			user_id bigint(20) unsigned NOT NULL DEFAULT 0,
			parent_id bigint(20) unsigned NOT NULL DEFAULT 0,
			body text NOT NULL,
			like_count bigint(20) unsigned NOT NULL DEFAULT 0,
			dislike_count bigint(20) unsigned NOT NULL DEFAULT 0,
			reply_count bigint(20) unsigned NOT NULL DEFAULT 0,
			pinned tinyint(1) NOT NULL DEFAULT 0,
			creator_liked tinyint(1) NOT NULL DEFAULT 0,
			created_at datetime NOT NULL DEFAULT '0000-00-00 00:00:00',
			PRIMARY KEY  (id),
			KEY short_parent (short_id,parent_id,created_at),
			KEY top (short_id,parent_id,like_count),
			KEY user_id (user_id)
		) {$charset};";

		$comment_likes = 'CREATE TABLE ' . self::comment_likes() . " (
			id bigint(20) unsigned NOT NULL AUTO_INCREMENT,
			comment_id bigint(20) unsigned NOT NULL DEFAULT 0,
			user_id bigint(20) unsigned NOT NULL DEFAULT 0,
			created_at datetime NOT NULL DEFAULT '0000-00-00 00:00:00',
			PRIMARY KEY  (id),
			UNIQUE KEY comment_user (comment_id,user_id)
		) {$charset};";

		// A sound has no file of its own: it is the audio of the video it came
		// from, and `origin_short_id` is where it is played from. Storing a
		// second copy of the same bytes would double the bill for nothing.
		$sounds = 'CREATE TABLE ' . self::sounds() . " (
			id bigint(20) unsigned NOT NULL AUTO_INCREMENT,
			title varchar(191) NOT NULL DEFAULT '',
			author varchar(191) NOT NULL DEFAULT '',
			origin_short_id bigint(20) unsigned NOT NULL DEFAULT 0,
			cover_key varchar(255) NOT NULL DEFAULT '',
			created_by bigint(20) unsigned NOT NULL DEFAULT 0,
			use_count bigint(20) unsigned NOT NULL DEFAULT 0,
			created_at datetime NOT NULL DEFAULT '0000-00-00 00:00:00',
			PRIMARY KEY  (id),
			KEY origin_short_id (origin_short_id),
			KEY use_count (use_count)
		) {$charset};";

		$follows = 'CREATE TABLE ' . self::follows() . " (
			id bigint(20) unsigned NOT NULL AUTO_INCREMENT,
			follower_id bigint(20) unsigned NOT NULL DEFAULT 0,
			target_id bigint(20) unsigned NOT NULL DEFAULT 0,
			created_at datetime NOT NULL DEFAULT '0000-00-00 00:00:00',
			PRIMARY KEY  (id),
			UNIQUE KEY follower_target (follower_id,target_id),
			KEY target_id (target_id)
		) {$charset};";

		// Not a statistic anybody is shown per row: this is what keeps the
		// feed from handing back the same video tomorrow. Old rows are pruned
		// rather than kept forever.
		$views = 'CREATE TABLE ' . self::views() . " (
			id bigint(20) unsigned NOT NULL AUTO_INCREMENT,
			short_id bigint(20) unsigned NOT NULL DEFAULT 0,
			user_id bigint(20) unsigned NOT NULL DEFAULT 0,
			created_at datetime NOT NULL DEFAULT '0000-00-00 00:00:00',
			PRIMARY KEY  (id),
			UNIQUE KEY short_user (short_id,user_id),
			KEY user_created (user_id,created_at)
		) {$charset};";

		$queue = 'CREATE TABLE ' . self::notify_queue() . " (
			id bigint(20) unsigned NOT NULL AUTO_INCREMENT,
			to_user bigint(20) unsigned NOT NULL DEFAULT 0,
			type varchar(32) NOT NULL DEFAULT '',
			title varchar(191) NOT NULL DEFAULT '',
			body text NOT NULL,
			data longtext NOT NULL,
			attempts tinyint(3) unsigned NOT NULL DEFAULT 0,
			created_at datetime NOT NULL DEFAULT '0000-00-00 00:00:00',
			claimed_at datetime DEFAULT NULL,
			token varchar(32) NOT NULL DEFAULT '',
			PRIMARY KEY  (id),
			KEY waiting (claimed_at,id),
			KEY to_user (to_user)
		) {$charset};";

		// A repost is a pointer, not a copy: the video stays where it was made
		// and only its owner's numbers change.
		$reposts = 'CREATE TABLE ' . self::reposts() . " (
			id bigint(20) unsigned NOT NULL AUTO_INCREMENT,
			short_id bigint(20) unsigned NOT NULL DEFAULT 0,
			user_id bigint(20) unsigned NOT NULL DEFAULT 0,
			created_at datetime NOT NULL DEFAULT '0000-00-00 00:00:00',
			PRIMARY KEY  (id),
			UNIQUE KEY short_user (short_id,user_id),
			KEY user_created (user_id,created_at)
		) {$charset};";

		$collections = 'CREATE TABLE ' . self::collections() . " (
			id bigint(20) unsigned NOT NULL AUTO_INCREMENT,
			user_id bigint(20) unsigned NOT NULL DEFAULT 0,
			name varchar(100) NOT NULL DEFAULT '',
			is_public tinyint(1) NOT NULL DEFAULT 0,
			created_at datetime NOT NULL DEFAULT '0000-00-00 00:00:00',
			PRIMARY KEY  (id),
			KEY user_id (user_id)
		) {$charset};";

		$collection_items = 'CREATE TABLE ' . self::collection_items() . " (
			id bigint(20) unsigned NOT NULL AUTO_INCREMENT,
			collection_id bigint(20) unsigned NOT NULL DEFAULT 0,
			short_id bigint(20) unsigned NOT NULL DEFAULT 0,
			created_at datetime NOT NULL DEFAULT '0000-00-00 00:00:00',
			PRIMARY KEY  (id),
			UNIQUE KEY shelf_short (collection_id,short_id),
			KEY short_id (short_id)
		) {$charset};";

		$playlists = 'CREATE TABLE ' . self::playlists() . " (
			id bigint(20) unsigned NOT NULL AUTO_INCREMENT,
			user_id bigint(20) unsigned NOT NULL DEFAULT 0,
			name varchar(100) NOT NULL DEFAULT '',
			created_at datetime NOT NULL DEFAULT '0000-00-00 00:00:00',
			PRIMARY KEY  (id),
			KEY user_id (user_id)
		) {$charset};";

		// `position` orders the list; the play button hands the next row the
		// client asked for, not whatever the database happens to return.
		$playlist_items = 'CREATE TABLE ' . self::playlist_items() . " (
			id bigint(20) unsigned NOT NULL AUTO_INCREMENT,
			playlist_id bigint(20) unsigned NOT NULL DEFAULT 0,
			short_id bigint(20) unsigned NOT NULL DEFAULT 0,
			position int(10) unsigned NOT NULL DEFAULT 0,
			created_at datetime NOT NULL DEFAULT '0000-00-00 00:00:00',
			PRIMARY KEY  (id),
			UNIQUE KEY list_short (playlist_id,short_id),
			KEY list_position (playlist_id,position),
			KEY short_id (short_id)
		) {$charset};";

		// One row per direction-free relation: whoever asked first, the pair
		// is hidden both ways (see Support\ShortPrivacy::blocked_between()).
		$blocks = 'CREATE TABLE ' . self::blocks() . " (
			id bigint(20) unsigned NOT NULL AUTO_INCREMENT,
			blocker_id bigint(20) unsigned NOT NULL DEFAULT 0,
			blocked_id bigint(20) unsigned NOT NULL DEFAULT 0,
			created_at datetime NOT NULL DEFAULT '0000-00-00 00:00:00',
			PRIMARY KEY  (id),
			UNIQUE KEY pair (blocker_id,blocked_id),
			KEY blocked_id (blocked_id)
		) {$charset};";

		// One report per reporter per target: a hundred taps of "report" are
		// one complaint, not a hundred.
		$reports = 'CREATE TABLE ' . self::reports() . " (
			id bigint(20) unsigned NOT NULL AUTO_INCREMENT,
			reporter_id bigint(20) unsigned NOT NULL DEFAULT 0,
			target_kind varchar(12) NOT NULL DEFAULT '',
			target_id bigint(20) unsigned NOT NULL DEFAULT 0,
			reason varchar(40) NOT NULL DEFAULT '',
			note text NOT NULL,
			status varchar(12) NOT NULL DEFAULT 'open',
			created_at datetime NOT NULL DEFAULT '0000-00-00 00:00:00',
			PRIMARY KEY  (id),
			UNIQUE KEY reporter_target (reporter_id,target_kind,target_id),
			KEY target (target_kind,target_id),
			KEY status (status,created_at)
		) {$charset};";

		// comment_id is 0 for a mention in a caption and set for one in a
		// comment; short_id is always the video the mention appeared on.
		$mentions = 'CREATE TABLE ' . self::mentions() . " (
			id bigint(20) unsigned NOT NULL AUTO_INCREMENT,
			short_id bigint(20) unsigned NOT NULL DEFAULT 0,
			comment_id bigint(20) unsigned NOT NULL DEFAULT 0,
			user_id bigint(20) unsigned NOT NULL DEFAULT 0,
			created_at datetime NOT NULL DEFAULT '0000-00-00 00:00:00',
			PRIMARY KEY  (id),
			KEY user_id (user_id),
			KEY short_id (short_id),
			KEY comment_id (comment_id)
		) {$charset};";

		$comment_dislikes = 'CREATE TABLE ' . self::comment_dislikes() . " (
			id bigint(20) unsigned NOT NULL AUTO_INCREMENT,
			comment_id bigint(20) unsigned NOT NULL DEFAULT 0,
			user_id bigint(20) unsigned NOT NULL DEFAULT 0,
			created_at datetime NOT NULL DEFAULT '0000-00-00 00:00:00',
			PRIMARY KEY  (id),
			UNIQUE KEY comment_user (comment_id,user_id)
		) {$charset};";

		$profile_views = 'CREATE TABLE ' . self::profile_views() . " (
			id bigint(20) unsigned NOT NULL AUTO_INCREMENT,
			owner_id bigint(20) unsigned NOT NULL DEFAULT 0,
			viewer_id bigint(20) unsigned NOT NULL DEFAULT 0,
			day date NOT NULL DEFAULT '0000-00-00',
			PRIMARY KEY  (id),
			UNIQUE KEY owner_viewer_day (owner_id,viewer_id,day),
			KEY owner_day (owner_id,day)
		) {$charset};";

		$tables = array(
			$shorts,
			$tags,
			$likes,
			$saves,
			$comments,
			$comment_likes,
			$sounds,
			$follows,
			$views,
			$queue,
			$reposts,
			$collections,
			$collection_items,
			$playlists,
			$playlist_items,
			$blocks,
			$reports,
			$mentions,
			$comment_dislikes,
			$profile_views,
		);

		foreach ( $tables as $sql ) {
			// The same two steps the catalog goes through, for the same
			// reason: dbDelta splits on `;`, reads `--` as a column name, and
			// reports nothing when it skips one.
			$statement = CatalogSchema::for_delta( $sql );

			dbDelta( $statement );
			CatalogSchema::reconcile( $statement );
		}

		update_option( self::VERSION_OPTION, self::VERSION, false );
	}

	/**
	 * Install when the stored version is behind the code.
	 *
	 * Run on every load, not only on activation: a plugin updated by copying
	 * files over the old ones never fires its activation hook, and a site that
	 * upgrades that way would otherwise be running new code against tables
	 * that were never created.
	 */
	public static function maybe_upgrade(): void {
		if ( get_option( self::VERSION_OPTION ) === self::VERSION ) {
			return;
		}

		self::install();
	}

	/**
	 * Drop every AnimehTok table. Called only from uninstall.
	 */
	public static function drop(): void {
		global $wpdb;

		foreach ( self::all() as $table ) {
			// Table names come from $wpdb->prefix, never from input.
			$wpdb->query( 'DROP TABLE IF EXISTS ' . $table ); // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.DirectDatabaseQuery
		}

		delete_option( self::VERSION_OPTION );
	}

	/**
	 * Every table, for uninstall.
	 *
	 * @return array<int, string>
	 */
	public static function all(): array {
		return array(
			self::notify_queue(),
			self::views(),
			self::profile_views(),
			self::follows(),
			self::blocks(),
			self::mentions(),
			self::comment_dislikes(),
			self::comment_likes(),
			self::comments(),
			self::reports(),
			self::playlist_items(),
			self::playlists(),
			self::collection_items(),
			self::collections(),
			self::reposts(),
			self::saves(),
			self::likes(),
			self::tags(),
			self::sounds(),
			self::shorts(),
		);
	}

	/**
	 * The option to delete on uninstall.
	 */
	public static function version_option(): string {
		return self::VERSION_OPTION;
	}
}
