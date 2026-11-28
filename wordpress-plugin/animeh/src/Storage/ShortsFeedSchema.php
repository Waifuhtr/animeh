<?php
/**
 * AnimehTok Phase C tables: watch events, tag affinity, not-interested, and keyword filters.
 *
 * Kept in its own schema class with its own version option so Phase C installs
 * and upgrades independently of {@see ShortsSchema}. Nothing here references
 * `animeh_history`, `animeh_points` or `animeh_user_lists`.
 *
 * @package Animeh
 */

declare( strict_types = 1 );

namespace Animeh\Storage;

use Animeh\Plugin;

/**
 * Creates, upgrades and drops the AnimehTok feed ranking & history tables.
 */
final class ShortsFeedSchema {

	/**
	 * Bumped whenever any Phase C table definition changes.
	 */
	public const VERSION = '1';

	/**
	 * Option holding the installed schema version.
	 */
	private const VERSION_OPTION = 'animeh_shorts_feed_version';

	/**
	 * Guard so the daily pruning callback is hooked once per process.
	 */
	private static bool $cron_hooked = false;

	/**
	 * Daily aggregated watch events per user per video (pruned after 180 days).
	 */
	public static function watch(): string {
		global $wpdb;
		return $wpdb->prefix . 'animeh_short_watch';
	}

	/**
	 * Per-user hashtag interest scores (capped to top 30 per user).
	 */
	public static function tag_affinity(): string {
		global $wpdb;
		return $wpdb->prefix . 'animeh_short_tag_affinity';
	}

	/**
	 * Videos a viewer explicitly marked "Not Interested".
	 */
	public static function not_interested(): string {
		global $wpdb;
		return $wpdb->prefix . 'animeh_short_not_interested';
	}

	/**
	 * Per-user muted keywords excluded from the For You feed (up to 50 x 40 chars).
	 */
	public static function keyword_filters(): string {
		global $wpdb;
		return $wpdb->prefix . 'animeh_short_keyword_filters';
	}

	/**
	 * Create or upgrade the Phase C tables via dbDelta + CatalogSchema::reconcile.
	 */
	public static function install(): void {
		global $wpdb;

		require_once ABSPATH . 'wp-admin/includes/upgrade.php';

		$charset = $wpdb->get_charset_collate();

		$watch = 'CREATE TABLE ' . self::watch() . " (
			id bigint(20) unsigned NOT NULL AUTO_INCREMENT,
			short_id bigint(20) unsigned NOT NULL DEFAULT 0,
			user_id bigint(20) unsigned NOT NULL DEFAULT 0,
			watch_ms bigint(20) unsigned NOT NULL DEFAULT 0,
			loops int(10) unsigned NOT NULL DEFAULT 0,
			completed tinyint(1) NOT NULL DEFAULT 0,
			skipped tinyint(1) NOT NULL DEFAULT 0,
			day date NOT NULL DEFAULT '0000-00-00',
			updated_at datetime NOT NULL DEFAULT '0000-00-00 00:00:00',
			PRIMARY KEY  (id),
			UNIQUE KEY short_user_day (short_id,user_id,day),
			KEY user_day (user_id,day),
			KEY day (day)
		) {$charset};";

		$tag_affinity = 'CREATE TABLE ' . self::tag_affinity() . " (
			id bigint(20) unsigned NOT NULL AUTO_INCREMENT,
			user_id bigint(20) unsigned NOT NULL DEFAULT 0,
			tag_key varchar(100) NOT NULL DEFAULT '',
			score double NOT NULL DEFAULT 0,
			updated_at datetime NOT NULL DEFAULT '0000-00-00 00:00:00',
			PRIMARY KEY  (id),
			UNIQUE KEY user_tag (user_id,tag_key),
			KEY user_score (user_id,score)
		) {$charset};";

		$not_interested = 'CREATE TABLE ' . self::not_interested() . " (
			id bigint(20) unsigned NOT NULL AUTO_INCREMENT,
			user_id bigint(20) unsigned NOT NULL DEFAULT 0,
			short_id bigint(20) unsigned NOT NULL DEFAULT 0,
			created_at datetime NOT NULL DEFAULT '0000-00-00 00:00:00',
			PRIMARY KEY  (id),
			UNIQUE KEY user_short (user_id,short_id),
			KEY short_id (short_id)
		) {$charset};";

		$keyword_filters = 'CREATE TABLE ' . self::keyword_filters() . " (
			id bigint(20) unsigned NOT NULL AUTO_INCREMENT,
			user_id bigint(20) unsigned NOT NULL DEFAULT 0,
			keyword varchar(40) NOT NULL DEFAULT '',
			created_at datetime NOT NULL DEFAULT '0000-00-00 00:00:00',
			PRIMARY KEY  (id),
			UNIQUE KEY user_keyword (user_id,keyword),
			KEY user_created (user_id,created_at)
		) {$charset};";

		$tables = array(
			$watch,
			$tag_affinity,
			$not_interested,
			$keyword_filters,
		);

		foreach ( $tables as $sql ) {
			$statement = CatalogSchema::for_delta( $sql );

			dbDelta( $statement );
			CatalogSchema::reconcile( $statement );
		}

		update_option( self::VERSION_OPTION, self::VERSION, false );
	}

	/**
	 * Attach daily housekeeping and install tables when behind the code version.
	 */
	public static function maybe_upgrade(): void {
		if ( ! self::$cron_hooked ) {
			self::$cron_hooked = true;
			add_action( Plugin::CLEANUP_HOOK, array( ShortsFeedRanker::class, 'prune_watch' ) );
		}

		if ( get_option( self::VERSION_OPTION ) === self::VERSION ) {
			return;
		}

		self::install();
	}

	/**
	 * Drop every Phase C table and remove the version option. Called only on uninstall.
	 */
	public static function drop(): void {
		global $wpdb;

		foreach ( self::all() as $table ) {
			// Table names come from $wpdb->prefix, never from user input.
			$wpdb->query( 'DROP TABLE IF EXISTS ' . $table ); // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.DirectDatabaseQuery
		}

		delete_option( self::VERSION_OPTION );
	}

	/**
	 * Every Phase C table, for uninstall.
	 *
	 * @return array<int, string>
	 */
	public static function all(): array {
		return array(
			self::keyword_filters(),
			self::not_interested(),
			self::tag_affinity(),
			self::watch(),
		);
	}

	/**
	 * The option deleted on uninstall.
	 */
	public static function version_option(): string {
		return self::VERSION_OPTION;
	}
}
