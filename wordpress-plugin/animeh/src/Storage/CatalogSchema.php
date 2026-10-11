<?php
/**
 * The catalog's tables.
 *
 * Deliberately not WordPress posts. An episode is not a document: it has a
 * numeric ordering, a parent season, several media sources and a per-user
 * playback position, and expressing that as post meta means a self-join for
 * every list query and no way to index the ordering. Custom tables cost an
 * installer and give correct queries.
 *
 * The naming is `work` rather than `anime` where a row could later describe a
 * manga: §20 asks for the manga reader to be addable without a migration, and
 * renaming a column later is the part that hurts.
 *
 * @package Animeh
 */

declare( strict_types = 1 );

namespace Animeh\Storage;

/**
 * Creates and upgrades the catalog tables.
 */
final class CatalogSchema {

	/**
	 * Bumped whenever a table definition changes.
	 */
	public const VERSION = '13';

	/**
	 * Option holding the installed catalog version.
	 */
	private const VERSION_OPTION = 'animeh_catalog_version';

	/**
	 * Kinds a work can be. Manga is listed now so the column never has to grow.
	 */
	public const KIND_ANIME = 'anime';

	/**
	 * Manga, reserved for the reader in a later phase.
	 */
	public const KIND_MANGA = 'manga';

	/**
	 * A novel: chapters are text, read in the novel reader.
	 */
	public const KIND_NOVEL = 'novel';

	/**
	 * Works: one row per anime (later, per manga).
	 */
	public static function works(): string {
		global $wpdb;
		return $wpdb->prefix . 'animeh_works';
	}

	/**
	 * Seasons within a work.
	 */
	public static function seasons(): string {
		global $wpdb;
		return $wpdb->prefix . 'animeh_seasons';
	}

	/**
	 * Episodes (later, chapters).
	 */
	public static function episodes(): string {
		global $wpdb;
		return $wpdb->prefix . 'animeh_episodes';
	}

	/**
	 * Media attached to an episode: video renditions, subtitles, fonts.
	 */
	public static function sources(): string {
		global $wpdb;
		return $wpdb->prefix . 'animeh_sources';
	}

	/**
	 * Per-user playback positions.
	 */
	public static function history(): string {
		global $wpdb;
		return $wpdb->prefix . 'animeh_history';
	}

	/**
	 * Per-user library entries: favourites and the watchlist.
	 */
	public static function library(): string {
		global $wpdb;
		return $wpdb->prefix . 'animeh_library';
	}

	/**
	 * Issued API tokens, stored as hashes.
	 */
	public static function tokens(): string {
		global $wpdb;
		return $wpdb->prefix . 'animeh_tokens';
	}

	/**
	 * Announcements pushed to the app.
	 */
	public static function announcements(): string {
		global $wpdb;
		return $wpdb->prefix . 'animeh_announcements';
	}

	/**
	 * Structured application log.
	 */
	public static function logs(): string {
		global $wpdb;
		return $wpdb->prefix . 'animeh_logs';
	}

	/**
	 * User reviews: one per user per work, scored out of ten.
	 */
	public static function reviews(): string {
		global $wpdb;
		return $wpdb->prefix . 'animeh_reviews';
	}

	/**
	 * Agree/disagree votes on a review.
	 */
	public static function review_votes(): string {
		global $wpdb;
		return $wpdb->prefix . 'animeh_review_votes';
	}

	/**
	 * Display names for catalog vocabulary: genres, statuses, formats, seasons.
	 *
	 * The imported value stays the key — matching and filtering keep working on
	 * `comedy` whatever it is shown as — and only the label the reader sees is
	 * editable. Translating the stored value instead would break every existing
	 * filter the moment someone renamed one.
	 */
	public static function terms(): string {
		global $wpdb;
		return $wpdb->prefix . 'animeh_terms';
	}

	/**
	 * Reports raised against a review.
	 */
	public static function review_reports(): string {
		global $wpdb;
		return $wpdb->prefix . 'animeh_review_reports';
	}

	/**
	 * Suspensions and bans.
	 *
	 * A row is the sanction itself rather than a flag on the user, so the
	 * reason and who imposed it survive it being lifted — which is what makes
	 * a second offence tellable from a first.
	 */
	public static function bans(): string {
		global $wpdb;
		return $wpdb->prefix . 'animeh_bans';
	}

	/**
	 * The friend graph: one row per direction, so a request and its acceptance
	 * are the same two rows in two states rather than two different tables.
	 */
	public static function friends(): string {
		global $wpdb;
		return $wpdb->prefix . 'animeh_friends';
	}

	/**
	 * Watch-party rooms.
	 *
	 * This table holds only what has to outlive a moment: who opened the room,
	 * what is being watched, and the code the invite link carries. The playhead,
	 * the chat and who is currently present live in Firebase, because those
	 * change several times a second and a WordPress install is the wrong place
	 * to put that.
	 */
	public static function rooms(): string {
		global $wpdb;
		return $wpdb->prefix . 'animeh_rooms';
	}

	/**
	 * Who has been in a room, so an invite can be checked against it.
	 */
	public static function room_members(): string {
		global $wpdb;
		return $wpdb->prefix . 'animeh_room_members';
	}

	/**
	 * Push tokens, one row per install.
	 */
	public static function devices(): string {
		global $wpdb;
		return $wpdb->prefix . 'animeh_devices';
	}

	/**
	 * The points ledger: one row per thing that moved a balance.
	 *
	 * A ledger rather than a column on the user, because "how many points has
	 * this account got" and "where did they come from" are the same question
	 * asked twice, and a single number can only answer the first one — and
	 * cannot be audited when it turns out to be wrong.
	 */
	public static function points(): string {
		global $wpdb;
		return $wpdb->prefix . 'animeh_points';
	}

	/**
	 * The avatar frames on offer.
	 */
	public static function frames(): string {
		global $wpdb;
		return $wpdb->prefix . 'animeh_frames';
	}

	/**
	 * The custom emojis an administrator has added.
	 */
	public static function emojis(): string {
		global $wpdb;
		return $wpdb->prefix . 'animeh_emojis';
	}

	/**
	 * Who owns which frame.
	 */
	public static function user_frames(): string {
		global $wpdb;
		return $wpdb->prefix . 'animeh_user_frames';
	}

	/**
	 * The text of each novel chapter.
	 */
	public static function chapter_texts(): string {
		global $wpdb;
		return $wpdb->prefix . 'animeh_chapter_texts';
	}

	/**
	 * Every catalog table, unprefixed — the snapshot reads this list.
	 *
	 * @return string[]
	 */
	public static function table_names(): array {
		return array(
			'animeh_works',
			'animeh_seasons',
			'animeh_episodes',
			'animeh_sources',
			// A novel chapter's words are the chapter: without them the row
			// is a title and nothing to read.
			'animeh_chapter_texts',
			'animeh_history',
			'animeh_library',
			'animeh_announcements',
			'animeh_reviews',
			'animeh_review_votes',
			'animeh_review_reports',
			'animeh_terms',
			'animeh_bans',
			'animeh_friends',
			// Points are somebody's balance and the frames they paid for, so
			// they are backed up: losing them is losing something earned.
			'animeh_points',
			'animeh_frames',
			'animeh_user_frames',
			// Rooms and devices are deliberately absent: a room is worthless
			// the moment the people in it have gone, and a push token belongs
			// to an install rather than to the library being backed up.
		);
	}

	/**
	 * Create or update the tables.
	 */
	public static function install(): void {
		global $wpdb;

		require_once ABSPATH . 'wp-admin/includes/upgrade.php';

		$charset = $wpdb->get_charset_collate();

		// `slug` is unique so an app can link to /anime/naruto rather than an
		// id, and `tenrai_id` is unique-nullable so importing the same title
		// twice updates rather than duplicates.
		$works = 'CREATE TABLE ' . self::works() . " (
			id bigint(20) unsigned NOT NULL AUTO_INCREMENT,
			kind varchar(16) NOT NULL DEFAULT 'anime',
			tenrai_id bigint(20) unsigned NOT NULL DEFAULT 0,
			mal_id bigint(20) unsigned NOT NULL DEFAULT 0,
			-- Remembered so refreshing artwork does not have to search by
			-- title again, which is the step that can pick the wrong show.
			tmdb_id bigint(20) unsigned NOT NULL DEFAULT 0,
			-- A gallery id, for a manga imported from that source. Separate
			-- from `mal_id` because they number different things and a work
			-- can carry both.
			nh_id bigint(20) unsigned NOT NULL DEFAULT 0,
			-- The MangaBaka series a manga or novel was filled from, so a
			-- second import updates it instead of adding a copy.
			mangabaka_id bigint(20) unsigned NOT NULL DEFAULT 0,
			slug varchar(191) NOT NULL DEFAULT '',
			title varchar(255) NOT NULL DEFAULT '',
			title_english varchar(255) NOT NULL DEFAULT '',
			title_japanese varchar(255) NOT NULL DEFAULT '',
			synonyms longtext NOT NULL,
			synopsis longtext NOT NULL,
			poster_url varchar(512) NOT NULL DEFAULT '',
			banner_url varchar(512) NOT NULL DEFAULT '',
			trailer_url varchar(512) NOT NULL DEFAULT '',
			score decimal(4,2) NOT NULL DEFAULT 0.00,
			popularity int(10) unsigned NOT NULL DEFAULT 0,
			year smallint(5) unsigned NOT NULL DEFAULT 0,
			season varchar(16) NOT NULL DEFAULT '',
			status varchar(32) NOT NULL DEFAULT '',
			format varchar(32) NOT NULL DEFAULT '',
			rating varchar(32) NOT NULL DEFAULT '',
			studio varchar(191) NOT NULL DEFAULT '',
			genres longtext NOT NULL,
			-- Who drew and wrote it. A studio makes an anime and a person
			-- makes a manga; the two do not fit in one column without one of
			-- them reading as a lie.
			author varchar(191) NOT NULL DEFAULT '',
			total_episodes smallint(5) unsigned NOT NULL DEFAULT 0,
			duration_seconds int(10) unsigned NOT NULL DEFAULT 0,
			published tinyint(1) NOT NULL DEFAULT 0,
			-- Not a filter and not a rating: it only decides whether the app
			-- asks before playing. Off unless somebody says otherwise, because
			-- a wrong guess in this direction is only an extra tap, and in the
			-- other direction it is the thing the flag exists to prevent.
			adult tinyint(1) NOT NULL DEFAULT 0,
			created_by bigint(20) unsigned NOT NULL DEFAULT 0,
			created_at datetime NOT NULL DEFAULT '0000-00-00 00:00:00',
			updated_at datetime NOT NULL DEFAULT '0000-00-00 00:00:00',
			PRIMARY KEY  (id),
			UNIQUE KEY slug (slug),
			KEY kind_published (kind,published),
			KEY tenrai_id (tenrai_id),
			KEY tmdb_id (tmdb_id),
			KEY score (score),
			KEY updated_at (updated_at),
			KEY year_season (year,season)
		) {$charset};";

		$seasons = 'CREATE TABLE ' . self::seasons() . " (
			id bigint(20) unsigned NOT NULL AUTO_INCREMENT,
			work_id bigint(20) unsigned NOT NULL DEFAULT 0,
			number smallint(5) unsigned NOT NULL DEFAULT 1,
			title varchar(255) NOT NULL DEFAULT '',
			created_at datetime NOT NULL DEFAULT '0000-00-00 00:00:00',
			PRIMARY KEY  (id),
			UNIQUE KEY work_number (work_id,number)
		) {$charset};";

		// intro/outro markers are seconds into the episode; -1 means unset, so
		// that a genuine marker at 0 is distinguishable from "not marked".
		$episodes = 'CREATE TABLE ' . self::episodes() . " (
			id bigint(20) unsigned NOT NULL AUTO_INCREMENT,
			work_id bigint(20) unsigned NOT NULL DEFAULT 0,
			season_number smallint(5) unsigned NOT NULL DEFAULT 1,
			-- Decimal, because chapter 10.5 exists and is a different chapter
			-- from 10. An anime episode simply stores a whole number here and
			-- the payload still sends it as one, so nothing that reads this
			-- column today changes.
			number decimal(8,2) NOT NULL DEFAULT 1.00,
			title varchar(255) NOT NULL DEFAULT '',
			synopsis longtext NOT NULL,
			thumbnail_url varchar(512) NOT NULL DEFAULT '',
			duration_seconds int(10) unsigned NOT NULL DEFAULT 0,
			intro_start int(11) NOT NULL DEFAULT -1,
			intro_end int(11) NOT NULL DEFAULT -1,
			outro_start int(11) NOT NULL DEFAULT -1,
			filler tinyint(1) NOT NULL DEFAULT 0,
			published tinyint(1) NOT NULL DEFAULT 0,
			published_at datetime NOT NULL DEFAULT '0000-00-00 00:00:00',
			created_at datetime NOT NULL DEFAULT '0000-00-00 00:00:00',
			updated_at datetime NOT NULL DEFAULT '0000-00-00 00:00:00',
			PRIMARY KEY  (id),
			UNIQUE KEY work_season_number (work_id,season_number,number),
			KEY work_published (work_id,published),
			KEY published_at (published_at)
		) {$charset};";

		// One table for every kind of attached media. A video rendition, a
		// subtitle track and a font differ in which columns matter, not in
		// their relationship to an episode.
		$sources = 'CREATE TABLE ' . self::sources() . " (
			id bigint(20) unsigned NOT NULL AUTO_INCREMENT,
			episode_id bigint(20) unsigned NOT NULL DEFAULT 0,
			work_id bigint(20) unsigned NOT NULL DEFAULT 0,
			kind varchar(16) NOT NULL DEFAULT 'video',
			label varchar(191) NOT NULL DEFAULT '',
			language varchar(16) NOT NULL DEFAULT '',
			storage_key varchar(512) NOT NULL DEFAULT '',
			external_url varchar(512) NOT NULL DEFAULT '',
			mime varchar(64) NOT NULL DEFAULT '',
			height smallint(5) unsigned NOT NULL DEFAULT 0,
			size_bytes bigint(20) unsigned NOT NULL DEFAULT 0,
			is_default tinyint(1) NOT NULL DEFAULT 0,
			sort_order smallint(5) unsigned NOT NULL DEFAULT 0,
			created_at datetime NOT NULL DEFAULT '0000-00-00 00:00:00',
			PRIMARY KEY  (id),
			KEY episode_kind (episode_id,kind),
			KEY work_kind (work_id,kind)
		) {$charset};";

		// A novel chapter's text, one row per chapter. Its own table rather
		// than a column on `episodes`: every episode list in the plugin
		// selects `*`, and a longtext there would drag whole chapters through
		// every catalogue query. The pictures in the text are `sources` rows
		// with kind = image, referenced from the text as `img:<id>`.
		$chapter_texts = 'CREATE TABLE ' . self::chapter_texts() . " (
			episode_id bigint(20) unsigned NOT NULL,
			work_id bigint(20) unsigned NOT NULL DEFAULT 0,
			body longtext NOT NULL,
			word_count int(10) unsigned NOT NULL DEFAULT 0,
			source varchar(16) NOT NULL DEFAULT '',
			updated_at datetime NOT NULL DEFAULT '0000-00-00 00:00:00',
			PRIMARY KEY  (episode_id),
			KEY work_id (work_id)
		) {$charset};";

		// One row per user per episode. The unique key is what makes the
		// progress write an upsert rather than a read-then-write race.
		$history = 'CREATE TABLE ' . self::history() . " (
			id bigint(20) unsigned NOT NULL AUTO_INCREMENT,
			user_id bigint(20) unsigned NOT NULL DEFAULT 0,
			work_id bigint(20) unsigned NOT NULL DEFAULT 0,
			episode_id bigint(20) unsigned NOT NULL DEFAULT 0,
			position_seconds int(10) unsigned NOT NULL DEFAULT 0,
			duration_seconds int(10) unsigned NOT NULL DEFAULT 0,
			-- Seconds actually played, which is not the position: skipping to
			-- the end sets a high position while nothing was watched. Only this
			-- column decides whether an episode counts, and it is what the
			-- profile's total is summed from.
			watched_seconds int(10) unsigned NOT NULL DEFAULT 0,
			completed tinyint(1) NOT NULL DEFAULT 0,
			updated_at datetime NOT NULL DEFAULT '0000-00-00 00:00:00',
			PRIMARY KEY  (id),
			UNIQUE KEY user_episode (user_id,episode_id),
			KEY user_updated (user_id,updated_at),
			KEY user_work (user_id,work_id)
		) {$charset};";

		$library = 'CREATE TABLE ' . self::library() . " (
			id bigint(20) unsigned NOT NULL AUTO_INCREMENT,
			user_id bigint(20) unsigned NOT NULL DEFAULT 0,
			work_id bigint(20) unsigned NOT NULL DEFAULT 0,
			list varchar(16) NOT NULL DEFAULT 'favorite',
			created_at datetime NOT NULL DEFAULT '0000-00-00 00:00:00',
			PRIMARY KEY  (id),
			UNIQUE KEY user_work_list (user_id,work_id,list),
			KEY user_list (user_id,list)
		) {$charset};";

		// Only the hash is stored: a database read must not yield a working
		// session. `family` groups an access token with the refresh token that
		// minted it, so revoking one device revokes both.
		$tokens = 'CREATE TABLE ' . self::tokens() . " (
			id bigint(20) unsigned NOT NULL AUTO_INCREMENT,
			user_id bigint(20) unsigned NOT NULL DEFAULT 0,
			token_hash char(64) NOT NULL DEFAULT '',
			kind varchar(16) NOT NULL DEFAULT 'access',
			family char(32) NOT NULL DEFAULT '',
			device varchar(191) NOT NULL DEFAULT '',
			issued_at datetime NOT NULL DEFAULT '0000-00-00 00:00:00',
			expires_at datetime NOT NULL DEFAULT '0000-00-00 00:00:00',
			revoked_at datetime NULL DEFAULT NULL,
			PRIMARY KEY  (id),
			UNIQUE KEY token_hash (token_hash),
			KEY user_kind (user_id,kind),
			KEY family (family),
			KEY expires_at (expires_at)
		) {$charset};";

		$announcements = 'CREATE TABLE ' . self::announcements() . " (
			id bigint(20) unsigned NOT NULL AUTO_INCREMENT,
			title varchar(255) NOT NULL DEFAULT '',
			body longtext NOT NULL,
			link varchar(512) NOT NULL DEFAULT '',
			audience varchar(16) NOT NULL DEFAULT 'all',
			published tinyint(1) NOT NULL DEFAULT 1,
			starts_at datetime NOT NULL DEFAULT '0000-00-00 00:00:00',
			ends_at datetime NULL DEFAULT NULL,
			created_by bigint(20) unsigned NOT NULL DEFAULT 0,
			created_at datetime NOT NULL DEFAULT '0000-00-00 00:00:00',
			PRIMARY KEY  (id),
			KEY published_starts (published,starts_at)
		) {$charset};";

		$logs = 'CREATE TABLE ' . self::logs() . " (
			id bigint(20) unsigned NOT NULL AUTO_INCREMENT,
			level varchar(16) NOT NULL DEFAULT 'info',
			code varchar(64) NOT NULL DEFAULT '',
			message text NOT NULL,
			context longtext NOT NULL,
			user_id bigint(20) unsigned NOT NULL DEFAULT 0,
			created_at datetime NOT NULL DEFAULT '0000-00-00 00:00:00',
			PRIMARY KEY  (id),
			KEY level_created (level,created_at),
			KEY created_at (created_at)
		) {$charset};";

		// One review per user per work, enforced by the unique key so a second
		// submission edits the first rather than stacking. The vote counters are
		// kept on the row: sorting a work's reviews by how many people found
		// them useful is the common read, and counting the votes table on every
		// list would be a join per review.
		$reviews = 'CREATE TABLE ' . self::reviews() . " (
			id bigint(20) unsigned NOT NULL AUTO_INCREMENT,
			work_id bigint(20) unsigned NOT NULL DEFAULT 0,
			user_id bigint(20) unsigned NOT NULL DEFAULT 0,
			score tinyint(3) unsigned NOT NULL DEFAULT 0,
			body longtext NOT NULL,
			spoiler tinyint(1) NOT NULL DEFAULT 0,
			up_votes int(10) unsigned NOT NULL DEFAULT 0,
			down_votes int(10) unsigned NOT NULL DEFAULT 0,
			created_at datetime NOT NULL DEFAULT '0000-00-00 00:00:00',
			updated_at datetime NOT NULL DEFAULT '0000-00-00 00:00:00',
			PRIMARY KEY  (id),
			UNIQUE KEY user_work (user_id,work_id),
			KEY work_created (work_id,created_at),
			KEY work_score (work_id,score)
		) {$charset};";

		// The unique key is what makes a repeated tap change a vote instead of
		// adding another one, and what lets the counters above be trusted.
		$review_votes = 'CREATE TABLE ' . self::review_votes() . " (
			id bigint(20) unsigned NOT NULL AUTO_INCREMENT,
			review_id bigint(20) unsigned NOT NULL DEFAULT 0,
			user_id bigint(20) unsigned NOT NULL DEFAULT 0,
			vote tinyint(4) NOT NULL DEFAULT 0,
			created_at datetime NOT NULL DEFAULT '0000-00-00 00:00:00',
			PRIMARY KEY  (id),
			UNIQUE KEY review_user (review_id,user_id),
			KEY review_id (review_id)
		) {$charset};";

		// A report is kept after it is dealt with rather than deleted: "this
		// user reports everything" is only visible with the history intact,
		// and so is "this reviewer has been reported by six people".
		$review_reports = 'CREATE TABLE ' . self::review_reports() . " (
			id bigint(20) unsigned NOT NULL AUTO_INCREMENT,
			review_id bigint(20) unsigned NOT NULL DEFAULT 0,
			work_id bigint(20) unsigned NOT NULL DEFAULT 0,
			reporter_id bigint(20) unsigned NOT NULL DEFAULT 0,
			reason varchar(32) NOT NULL DEFAULT 'other',
			note text NOT NULL,
			status varchar(16) NOT NULL DEFAULT 'open',
			handled_by bigint(20) unsigned NOT NULL DEFAULT 0,
			handled_at datetime NULL DEFAULT NULL,
			created_at datetime NOT NULL DEFAULT '0000-00-00 00:00:00',
			PRIMARY KEY  (id),
			UNIQUE KEY review_reporter (review_id,reporter_id),
			KEY status_created (status,created_at),
			KEY review_id (review_id)
		) {$charset};";

		// `expires_at` NULL is permanent and a timestamp is a suspension; one
		// table rather than two because lifting one early and letting the other
		// lapse are the same operation on the same row.
		$bans = 'CREATE TABLE ' . self::bans() . " (
			id bigint(20) unsigned NOT NULL AUTO_INCREMENT,
			user_id bigint(20) unsigned NOT NULL DEFAULT 0,
			reason varchar(255) NOT NULL DEFAULT '',
			note text NOT NULL,
			expires_at datetime NULL DEFAULT NULL,
			lifted_at datetime NULL DEFAULT NULL,
			created_by bigint(20) unsigned NOT NULL DEFAULT 0,
			created_at datetime NOT NULL DEFAULT '0000-00-00 00:00:00',
			PRIMARY KEY  (id),
			KEY user_lifted (user_id,lifted_at),
			KEY expires_at (expires_at)
		) {$charset};";

		// One row per direction. `status` on the row someone was sent describes
		// what they did with it, and the pair being two rows is what makes
		// "who did I add" and "who added me" the same cheap indexed query.
		$friends = 'CREATE TABLE ' . self::friends() . " (
			id bigint(20) unsigned NOT NULL AUTO_INCREMENT,
			user_id bigint(20) unsigned NOT NULL DEFAULT 0,
			friend_id bigint(20) unsigned NOT NULL DEFAULT 0,
			status varchar(16) NOT NULL DEFAULT 'pending',
			created_at datetime NOT NULL DEFAULT '0000-00-00 00:00:00',
			updated_at datetime NOT NULL DEFAULT '0000-00-00 00:00:00',
			PRIMARY KEY  (id),
			UNIQUE KEY pair (user_id,friend_id),
			KEY friend_status (friend_id,status),
			KEY user_status (user_id,status)
		) {$charset};";

		// `code` is what the invite link carries, so it is unique and indexed;
		// it is random rather than the id because a guessable room link is a
		// stranger in your living room.
		$rooms = 'CREATE TABLE ' . self::rooms() . " (
			id bigint(20) unsigned NOT NULL AUTO_INCREMENT,
			code varchar(32) NOT NULL DEFAULT '',
			host_id bigint(20) unsigned NOT NULL DEFAULT 0,
			work_id bigint(20) unsigned NOT NULL DEFAULT 0,
			episode_id bigint(20) unsigned NOT NULL DEFAULT 0,
			created_at datetime NOT NULL DEFAULT '0000-00-00 00:00:00',
			last_seen_at datetime NOT NULL DEFAULT '0000-00-00 00:00:00',
			closed_at datetime NULL DEFAULT NULL,
			PRIMARY KEY  (id),
			UNIQUE KEY code (code),
			KEY host_closed (host_id,closed_at),
			KEY last_seen_at (last_seen_at)
		) {$charset};";

		$room_members = 'CREATE TABLE ' . self::room_members() . " (
			id bigint(20) unsigned NOT NULL AUTO_INCREMENT,
			room_id bigint(20) unsigned NOT NULL DEFAULT 0,
			user_id bigint(20) unsigned NOT NULL DEFAULT 0,
			joined_at datetime NOT NULL DEFAULT '0000-00-00 00:00:00',
			PRIMARY KEY  (id),
			UNIQUE KEY room_user (room_id,user_id),
			KEY user_id (user_id)
		) {$charset};";

		// One row per install rather than per user: a person with a phone and a
		// tablet should be told on both, and a token is what a notification is
		// addressed to.
		$devices = 'CREATE TABLE ' . self::devices() . " (
			id bigint(20) unsigned NOT NULL AUTO_INCREMENT,
			user_id bigint(20) unsigned NOT NULL DEFAULT 0,
			token varchar(255) NOT NULL DEFAULT '',
			platform varchar(16) NOT NULL DEFAULT 'android',
			created_at datetime NOT NULL DEFAULT '0000-00-00 00:00:00',
			last_seen_at datetime NOT NULL DEFAULT '0000-00-00 00:00:00',
			PRIMARY KEY  (id),
			UNIQUE KEY token (token),
			KEY user_id (user_id)
		) {$charset};";

		$terms = 'CREATE TABLE ' . self::terms() . " (
			id bigint(20) unsigned NOT NULL AUTO_INCREMENT,
			kind varchar(16) NOT NULL DEFAULT 'genre',
			source varchar(191) NOT NULL DEFAULT '',
			display varchar(191) NOT NULL DEFAULT '',
			updated_at datetime NOT NULL DEFAULT '0000-00-00 00:00:00',
			PRIMARY KEY  (id),
			UNIQUE KEY kind_source (kind,source)
		) {$charset};";

		// `award_key` is what makes an award happen once. Two progress reports
		// for the same episode arriving together — which is what a watch party
		// produces — both try to insert `episode:412`, and the unique index
		// lets exactly one of them through. Checking first and then writing
		// would pay twice and pass every test. It is nullable because a gift
		// from an administrator is repeatable by design, and MySQL treats each
		// NULL in a unique index as distinct.
		$points = 'CREATE TABLE ' . self::points() . " (
			id bigint(20) unsigned NOT NULL AUTO_INCREMENT,
			user_id bigint(20) unsigned NOT NULL DEFAULT 0,
			delta int(11) NOT NULL DEFAULT 0,
			reason varchar(32) NOT NULL DEFAULT '',
			award_key varchar(64) DEFAULT NULL,
			note varchar(191) NOT NULL DEFAULT '',
			granted_by bigint(20) unsigned NOT NULL DEFAULT 0,
			created_at datetime NOT NULL DEFAULT '0000-00-00 00:00:00',
			PRIMARY KEY  (id),
			UNIQUE KEY user_award (user_id,award_key),
			KEY user_created (user_id,created_at)
		) {$charset};";

		// `price` in points, `sort_order` so the shop has an order somebody
		// chose rather than whichever row was inserted first.
		$frames = 'CREATE TABLE ' . self::frames() . " (
			id bigint(20) unsigned NOT NULL AUTO_INCREMENT,
			slug varchar(64) NOT NULL DEFAULT '',
			name varchar(191) NOT NULL DEFAULT '',
			filename varchar(191) NOT NULL DEFAULT '',
			relative_path varchar(255) NOT NULL DEFAULT '',
			mime varchar(64) NOT NULL DEFAULT '',
			format varchar(16) NOT NULL DEFAULT '',
			animated tinyint(1) NOT NULL DEFAULT 0,
			width smallint(5) unsigned NOT NULL DEFAULT 0,
			height smallint(5) unsigned NOT NULL DEFAULT 0,
			size_bytes bigint(20) unsigned NOT NULL DEFAULT 0,
			sha256 char(64) NOT NULL DEFAULT '',
			price int(10) unsigned NOT NULL DEFAULT 0,
			rarity varchar(16) NOT NULL DEFAULT 'common',
			sort_order int(11) NOT NULL DEFAULT 0,
			published tinyint(1) NOT NULL DEFAULT 1,
			created_at datetime NOT NULL DEFAULT '0000-00-00 00:00:00',
			PRIMARY KEY  (id),
			UNIQUE KEY slug (slug),
			KEY listing (published,sort_order)
		) {$charset};";

		$user_frames = 'CREATE TABLE ' . self::user_frames() . " (
			id bigint(20) unsigned NOT NULL AUTO_INCREMENT,
			user_id bigint(20) unsigned NOT NULL DEFAULT 0,
			frame_id bigint(20) unsigned NOT NULL DEFAULT 0,
			acquired_at datetime NOT NULL DEFAULT '0000-00-00 00:00:00',
			PRIMARY KEY  (id),
			UNIQUE KEY user_frame (user_id,frame_id),
			KEY frame_id (frame_id)
		) {$charset};";

		// Typed between colons in chat, reactions and reviews: `:name:`.
		$emojis = 'CREATE TABLE ' . self::emojis() . " (
			id bigint(20) unsigned NOT NULL AUTO_INCREMENT,
			name varchar(32) NOT NULL DEFAULT '',
			relative_path varchar(255) NOT NULL DEFAULT '',
			format varchar(16) NOT NULL DEFAULT '',
			animated tinyint(1) NOT NULL DEFAULT 0,
			width smallint(5) unsigned NOT NULL DEFAULT 0,
			height smallint(5) unsigned NOT NULL DEFAULT 0,
			size_bytes bigint(20) unsigned NOT NULL DEFAULT 0,
			sort_order int(11) NOT NULL DEFAULT 0,
			created_at datetime NOT NULL DEFAULT '0000-00-00 00:00:00',
			PRIMARY KEY  (id),
			UNIQUE KEY name (name)
		) {$charset};";

		$tables = array(
			$works,
			$seasons,
			$episodes,
			$sources,
			$chapter_texts,
			$history,
			$library,
			$tokens,
			$announcements,
			$logs,
			$reviews,
			$review_votes,
			$review_reports,
			$terms,
			$bans,
			$friends,
			$rooms,
			$room_members,
			$devices,
			$points,
			$frames,
			$user_frames,
			$emojis,
		);

		foreach ( $tables as $sql ) {
			$statement = self::for_delta( $sql );

			dbDelta( $statement );

			// And then check, because dbDelta does not report what it missed.
			self::reconcile( $statement );
		}

		update_option( self::VERSION_OPTION, self::VERSION, false );
	}

	/**
	 * The statement as dbDelta needs to see it.
	 *
	 * dbDelta does not parse SQL. It splits its input on `;` and reads the
	 * field list with a single regex, so a table is only as long as its first
	 * semicolon. The comment above `author` read "makes a manga; the two do
	 * not fit in one column" — and that semicolon cut the works table in half.
	 * Every column after it was invisible, `author` among them, so it was
	 * never added and every manga insert failed with `Unknown column
	 * 'author'`. The upgrade still marked itself done.
	 *
	 * An `--` line is a hazard even without a semicolon: dbDelta reads it as a
	 * column called `--` and emits an ALTER that cannot parse.
	 *
	 * The comments belong next to the columns they explain, so they are
	 * removed on the way out rather than deleted.
	 *
	 * Public so a second schema — AnimehTok has its own tables — goes through
	 * the same safety net rather than growing its own copy of this lesson.
	 *
	 * @param string $sql Statement as written.
	 */
	public static function for_delta( string $sql ): string {
		$lines = array();

		foreach ( explode( "\n", $sql ) as $line ) {
			if ( 1 === preg_match( '/^\s*--/', $line ) ) {
				continue;
			}

			$lines[] = $line;
		}

		return implode( "\n", $lines );
	}

	/**
	 * Add any column the statement declares and the table does not have.
	 *
	 * dbDelta is asked to do this and usually does. When it does not it says
	 * nothing, the version option is written anyway, and the mismatch surfaces
	 * later as a failed insert on a site that believes it is up to date. This
	 * costs one `SHOW COLUMNS` per table per upgrade and removes that whole
	 * class of half-migrated install.
	 *
	 * Only additions: a column that exists is left exactly as it is, because
	 * changing a type is not something to do behind anyone's back.
	 *
	 * @param string $statement Comment-free statement.
	 */
	public static function reconcile( string $statement ): void {
		global $wpdb;

		if ( 1 !== preg_match( '/CREATE TABLE\s+(\S+)\s*\((.*)\)[^)]*$/ms', $statement, $parts ) ) {
			return;
		}

		$table = $parts[1];

		// Table names come from $wpdb->prefix, never from input.
		$present = $wpdb->get_col( 'SHOW COLUMNS FROM ' . $table ); // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.DirectDatabaseQuery
		if ( ! is_array( $present ) || array() === $present ) {
			return;
		}

		$present = array_map( 'strtolower', $present );

		foreach ( self::columns_in( $parts[2] ) as $name => $definition ) {
			if ( in_array( $name, $present, true ) ) {
				continue;
			}

			$wpdb->query( 'ALTER TABLE ' . $table . ' ADD COLUMN ' . $definition ); // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.DirectDatabaseQuery
		}
	}

	/**
	 * The columns a field list declares, as name => definition.
	 *
	 * Keys and constraints are not columns and are left to dbDelta.
	 *
	 * @param string $body Everything between the table's parentheses.
	 * @return array<string, string>
	 */
	public static function columns_in( string $body ): array {
		$columns = array();

		foreach ( explode( "\n", $body ) as $line ) {
			$line = trim( $line, " \t\n\r\0\x0B," );

			if ( '' === $line || 1 !== preg_match( '/^`?([a-z_][a-z0-9_]*)`?\s+\S/i', $line, $field ) ) {
				continue;
			}

			$name = strtolower( $field[1] );

			if ( in_array( $name, array( 'primary', 'unique', 'key', 'index', 'fulltext', 'spatial', 'constraint' ), true ) ) {
				continue;
			}

			$columns[ $name ] = $line;
		}

		return $columns;
	}

	/**
	 * Run the installer when the stored version is behind.
	 */
	public static function maybe_upgrade(): void {
		if ( get_option( self::VERSION_OPTION ) === self::VERSION ) {
			return;
		}
		self::install();
	}

	/**
	 * Drop every catalog table. Called only from uninstall.
	 */
	public static function drop(): void {
		global $wpdb;

		// Children first: a foreign key is not declared, but dropping in this
		// order keeps the database consistent if the run is interrupted.
		$tables = array(
			self::logs(),
			self::announcements(),
			self::tokens(),
			self::terms(),
			self::review_votes(),
			self::reviews(),
			self::library(),
			self::history(),
			self::sources(),
			self::chapter_texts(),
			self::episodes(),
			self::seasons(),
			self::works(),
		);

		foreach ( $tables as $table ) {
			// Names come from $wpdb->prefix, never from input.
			$wpdb->query( 'DROP TABLE IF EXISTS ' . $table ); // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.DirectDatabaseQuery
		}

		delete_option( self::VERSION_OPTION );
	}
}
