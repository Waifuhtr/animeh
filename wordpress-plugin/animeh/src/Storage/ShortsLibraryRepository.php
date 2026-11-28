<?php
/**
 * Persistence for AnimehTok profile library (B7) and moderation reports (B6).
 *
 * Keeps all queries on AnimehTok's own tables (Schema 4) and delegates video
 * visibility predicates to {@see ShortsRepository::visible_sql()} so privacy
 * rules stay in one place. Never references `animeh_history`, `animeh_points`
 * or `animeh_user_lists`.
 *
 * @package Animeh
 */

declare( strict_types = 1 );

namespace Animeh\Storage;

use WP_Error;

/**
 * Storage operations for pins, liked listings, collections, playlists,
 * profile views and moderation reports.
 */
final class ShortsLibraryRepository {

	/** Allowed report reasons. */
	public const REPORT_REASONS = array(
		'spam',
		'nudity',
		'violence',
		'hate',
		'harassment',
		'spoiler',
		'copyright',
		'other',
	);

	/** Maximum UTF-8 character length for collection and playlist names. */
	public const MAX_NAME_LENGTH = 40;

	/** Maximum UTF-8 character length for report notes. */
	public const MAX_NOTE_LENGTH = 500;

	/** Maximum pinned videos per creator profile. */
	public const MAX_PINS = 3;

	/** Maximum items returned per page. */
	public const MAX_PER_PAGE = 30;

	/** @var ShortsRepository */
	private ShortsRepository $shorts;

	/**
	 * Constructor.
	 *
	 * @param ShortsRepository|null $shorts Core shorts repository.
	 */
	public function __construct( ?ShortsRepository $shorts = null ) {
		$this->shorts = $shorts ?? new ShortsRepository();
	}

	/* ── Pure validation rules (unit-tested without WordPress) ───────── */

	/**
	 * Normalise and validate a report reason, or return null when invalid.
	 *
	 * @param string $raw Raw reason from request.
	 */
	public static function valid_reason( string $raw ): ?string {
		$clean = strtolower( trim( $raw ) );

		return in_array( $clean, self::REPORT_REASONS, true ) ? $clean : null;
	}

	/**
	 * Validate a collection or playlist name.
	 *
	 * Returns '' when valid, 'NAME_REQUIRED' when blank, or 'NAME_TOO_LONG'
	 * when longer than {@see self::MAX_NAME_LENGTH} UTF-8 characters.
	 *
	 * @param string $raw Raw name.
	 */
	public static function validate_name( string $raw ): string {
		$trimmed = trim( $raw );

		if ( '' === $trimmed ) {
			return 'NAME_REQUIRED';
		}

		if ( mb_strlen( $trimmed, 'UTF-8' ) > self::MAX_NAME_LENGTH ) {
			return 'NAME_TOO_LONG';
		}

		return '';
	}

	/**
	 * Whether a creator may pin another video given their current pin count.
	 *
	 * @param int  $current_pinned Number of currently pinned videos.
	 * @param bool $already_pinned Whether this video is already pinned.
	 */
	public static function can_pin( int $current_pinned, bool $already_pinned ): bool {
		return $already_pinned || $current_pinned < self::MAX_PINS;
	}

	/**
	 * Normalise a report queue filter status.
	 *
	 * @param string $raw Raw status parameter.
	 */
	public static function normalise_report_status( string $raw ): string {
		$clean = strtolower( trim( $raw ) );

		if ( in_array( $clean, array( 'open', 'dismissed', 'removed', 'all' ), true ) ) {
			return $clean;
		}

		return 'open';
	}

	/**
	 * Validate a moderation resolution action.
	 *
	 * @param string $raw Raw action parameter.
	 */
	public static function normalise_resolve_action( string $raw ): ?string {
		$clean = strtolower( trim( $raw ) );

		return in_array( $clean, array( 'dismiss', 'remove' ), true ) ? $clean : null;
	}

	/**
	 * Whether a profile visit should be recorded.
	 *
	 * Both accounts must have opted in, both must be valid signed-in ids, and
	 * a user never records a view on their own profile.
	 *
	 * @param bool $viewer_enabled Viewer opted in.
	 * @param bool $owner_enabled  Owner opted in.
	 * @param int  $viewer_id      Viewer user id.
	 * @param int  $owner_id       Profile owner user id.
	 */
	public static function profile_views_allowed(
		bool $viewer_enabled,
		bool $owner_enabled,
		int $viewer_id,
		int $owner_id
	): bool {
		return $viewer_enabled
			&& $owner_enabled
			&& $viewer_id > 0
			&& $owner_id > 0
			&& $viewer_id !== $owner_id;
	}

	/**
	 * Whether a viewer may read a user's liked videos tab.
	 *
	 * @param int  $owner_id     Profile owner user id.
	 * @param int  $viewer_id    Viewer user id (0 when signed out).
	 * @param bool $owner_public Whether owner enabled `animeh_tok_liked_public`.
	 */
	public static function liked_tab_visible( int $owner_id, int $viewer_id, bool $owner_public ): bool {
		if ( $owner_id <= 0 ) {
			return false;
		}

		return ( $viewer_id > 0 && $viewer_id === $owner_id ) || $owner_public;
	}

	/**
	 * Collapse whitespace and clamp text to `$max_chars` UTF-8 characters.
	 *
	 * Appends an ellipsis when truncated so moderation previews stay compact.
	 *
	 * @param string $raw       Raw text.
	 * @param int    $max_chars Maximum character count including ellipsis.
	 */
	public static function excerpt( string $raw, int $max_chars = 120 ): string {
		$clean = trim( (string) preg_replace( '/\s+/u', ' ', $raw ) );
		if ( '' === $clean || $max_chars <= 0 ) {
			return '';
		}

		if ( mb_strlen( $clean, 'UTF-8' ) <= $max_chars ) {
			return $clean;
		}

		if ( 1 === $max_chars ) {
			return '…';
		}

		return rtrim( mb_substr( $clean, 0, $max_chars - 1, 'UTF-8' ) ) . '…';
	}

	/* ── Blocking helper ─────────────────────────────────────────────── */

	/**
	 * Whether either account has blocked the other.
	 *
	 * Delegates to `ShortsRepository::blocked_between()` once available (B5),
	 * otherwise queries the indexed `shorts_blocks` table directly.
	 *
	 * @param int $user_a First user id.
	 * @param int $user_b Second user id.
	 */
	public function blocked_between( int $user_a, int $user_b ): bool {
		if ( $user_a <= 0 || $user_b <= 0 || $user_a === $user_b ) {
			return false;
		}

		if ( method_exists( $this->shorts, 'blocked_between' ) ) {
			return (bool) $this->shorts->blocked_between( $user_a, $user_b );
		}

		global $wpdb;

		$blocks = ShortsSchema::blocks();

		return (bool) $wpdb->get_var(
			$wpdb->prepare( // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.PreparedSQL.InterpolatedNotPrepared, WordPress.DB.DirectDatabaseQuery
				"SELECT 1 FROM {$blocks}
				 WHERE (blocker_id = %d AND blocked_id = %d)
				    OR (blocker_id = %d AND blocked_id = %d)
				 LIMIT 1",
				$user_a,
				$user_b,
				$user_b,
				$user_a
			)
		);
	}

	/* ── Profile videos, liked videos and pins (B7) ──────────────────── */

	/**
	 * A user's visible videos, pinned first then newest first.
	 *
	 * Fetches `$limit + 1` rows so callers can compute `has_more`.
	 *
	 * @param int    $user_id    Creator user id.
	 * @param int    $viewer     Viewer user id (0 when signed out).
	 * @param int    $limit      Page size.
	 * @param int    $offset     Offset.
	 * @param string $visibility 'all' or 'private' (owner only).
	 * @return array{rows: array<int, array<string, mixed>>, has_more: bool}
	 */
	public function user_videos(
		int $user_id,
		int $viewer,
		int $limit = 21,
		int $offset = 0,
		string $visibility = 'all'
	): array {
		global $wpdb;

		$limit  = $this->page_size( $limit );
		$offset = max( 0, $offset );

		if ( 'private' === $visibility && ( $viewer <= 0 || $viewer !== $user_id ) ) {
			return array(
				'rows'     => array(),
				'has_more' => false,
			);
		}

		$shorts  = ShortsSchema::shorts();
		$visible = $this->shorts->visible_sql( $viewer, 's' );
		$extra   = 'private' === $visibility ? " AND s.privacy IN ('self','private')" : '';

		$rows = $wpdb->get_results(
			$wpdb->prepare( // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.PreparedSQL.InterpolatedNotPrepared, WordPress.DB.DirectDatabaseQuery
				"SELECT s.* FROM {$shorts} s
				 WHERE s.user_id = %d AND s.published = 1 AND {$visible}{$extra}
				 ORDER BY (CASE WHEN s.pinned_at IS NOT NULL THEN 0 ELSE 1 END) ASC,
				          s.pinned_at DESC,
				          s.created_at DESC,
				          s.id DESC
				 LIMIT %d OFFSET %d",
				$user_id,
				$limit + 1,
				$offset
			),
			ARRAY_A
		);

		return $this->slice_page( is_array( $rows ) ? $rows : array(), $limit );
	}

	/**
	 * Videos liked by a user that remain visible to the viewer.
	 *
	 * @param int $user_id Profile owner whose likes are listed.
	 * @param int $viewer  Viewer user id (0 when signed out).
	 * @param int $limit   Page size.
	 * @param int $offset  Offset.
	 * @return array{rows: array<int, array<string, mixed>>, has_more: bool}
	 */
	public function user_liked( int $user_id, int $viewer, int $limit = 21, int $offset = 0 ): array {
		global $wpdb;

		$limit   = $this->page_size( $limit );
		$offset  = max( 0, $offset );
		$shorts  = ShortsSchema::shorts();
		$likes   = ShortsSchema::likes();
		$visible = $this->shorts->visible_sql( $viewer, 's' );

		$rows = $wpdb->get_results(
			$wpdb->prepare( // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.PreparedSQL.InterpolatedNotPrepared, WordPress.DB.DirectDatabaseQuery
				"SELECT s.* FROM {$shorts} s
				 INNER JOIN {$likes} l ON l.short_id = s.id AND l.user_id = %d
				 WHERE s.published = 1 AND {$visible}
				 ORDER BY l.created_at DESC, s.id DESC
				 LIMIT %d OFFSET %d",
				$user_id,
				$limit + 1,
				$offset
			),
			ARRAY_A
		);

		return $this->slice_page( is_array( $rows ) ? $rows : array(), $limit );
	}

	/**
	 * Count currently pinned videos for an owner.
	 *
	 * @param int $user_id Creator user id.
	 */
	public function pinned_count( int $user_id ): int {
		global $wpdb;

		$shorts = ShortsSchema::shorts();

		return (int) $wpdb->get_var(
			$wpdb->prepare( // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.PreparedSQL.InterpolatedNotPrepared, WordPress.DB.DirectDatabaseQuery
				"SELECT COUNT(*) FROM {$shorts} WHERE user_id = %d AND pinned_at IS NOT NULL",
				$user_id
			)
		);
	}

	/**
	 * Pin a video on its owner's profile.
	 *
	 * @param int $short_id Short id.
	 * @param int $user_id  Owner user id.
	 * @return string UTC `pinned_at` timestamp.
	 */
	public function pin( int $short_id, int $user_id ): string {
		global $wpdb;

		$now    = current_time( 'mysql', true );
		$shorts = ShortsSchema::shorts();

		$wpdb->query(
			$wpdb->prepare( // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.PreparedSQL.InterpolatedNotPrepared, WordPress.DB.DirectDatabaseQuery
				"UPDATE {$shorts} SET pinned_at = %s WHERE id = %d AND user_id = %d",
				$now,
				$short_id,
				$user_id
			)
		);

		return $now;
	}

	/**
	 * Remove a pin from a video.
	 *
	 * @param int $short_id Short id.
	 * @param int $user_id  Owner user id.
	 */
	public function unpin( int $short_id, int $user_id ): void {
		global $wpdb;

		$shorts = ShortsSchema::shorts();

		$wpdb->query(
			$wpdb->prepare( // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.PreparedSQL.InterpolatedNotPrepared, WordPress.DB.DirectDatabaseQuery
				"UPDATE {$shorts} SET pinned_at = NULL WHERE id = %d AND user_id = %d",
				$short_id,
				$user_id
			)
		);
	}

	/* ── Collections (B7) ────────────────────────────────────────────── */

	/**
	 * List collections belonging to a user.
	 *
	 * @param int  $user_id     Owner user id.
	 * @param bool $public_only Restrict to `is_public = 1`.
	 * @return array<int, array<string, mixed>>
	 */
	public function collections_by_user( int $user_id, bool $public_only = false ): array {
		global $wpdb;

		$table = ShortsSchema::collections();
		$where = $public_only ? 'user_id = %d AND is_public = 1' : 'user_id = %d';

		$rows = $wpdb->get_results(
			$wpdb->prepare( // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.PreparedSQL.InterpolatedNotPrepared, WordPress.DB.DirectDatabaseQuery
				"SELECT * FROM {$table} WHERE {$where} ORDER BY created_at DESC, id DESC",
				$user_id
			),
			ARRAY_A
		);

		return is_array( $rows ) ? $rows : array();
	}

	/**
	 * Fetch a single collection row.
	 *
	 * @param int $id Collection id.
	 * @return array<string, mixed>|null
	 */
	public function find_collection( int $id ): ?array {
		global $wpdb;

		$table = ShortsSchema::collections();
		$row   = $wpdb->get_row(
			$wpdb->prepare( "SELECT * FROM {$table} WHERE id = %d", $id ), // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.PreparedSQL.InterpolatedNotPrepared, WordPress.DB.DirectDatabaseQuery
			ARRAY_A
		);

		return is_array( $row ) ? $row : null;
	}

	/**
	 * Create a new collection.
	 *
	 * @param int    $user_id   Owner user id.
	 * @param string $name      Collection name (already validated).
	 * @param bool   $is_public Public visibility flag.
	 * @return int|WP_Error New collection id.
	 */
	public function create_collection( int $user_id, string $name, bool $is_public ) {
		global $wpdb;

		$inserted = $wpdb->insert( // phpcs:ignore WordPress.DB.DirectDatabaseQuery
			ShortsSchema::collections(),
			array(
				'user_id'    => $user_id,
				'name'       => $name,
				'is_public'  => $is_public ? 1 : 0,
				'created_at' => current_time( 'mysql', true ),
			)
		);

		if ( false === $inserted ) {
			return new WP_Error(
				'COLLECTION_CREATE_FAILED',
				__( 'Koleksiyon oluşturulamadı.', 'animeh' ),
				array( 'status' => 500 )
			);
		}

		return (int) $wpdb->insert_id;
	}

	/**
	 * Update collection fields.
	 *
	 * @param int                  $id     Collection id.
	 * @param array<string, mixed> $fields Columns to update (`name`, `is_public`).
	 */
	public function update_collection( int $id, array $fields ): void {
		global $wpdb;

		if ( array() === $fields ) {
			return;
		}

		$wpdb->update( // phpcs:ignore WordPress.DB.DirectDatabaseQuery
			ShortsSchema::collections(),
			$fields,
			array( 'id' => $id )
		);
	}

	/**
	 * Delete a collection and its item mappings.
	 *
	 * @param int $id Collection id.
	 */
	public function delete_collection( int $id ): void {
		global $wpdb;

		$wpdb->delete( ShortsSchema::collection_items(), array( 'collection_id' => $id ) ); // phpcs:ignore WordPress.DB.DirectDatabaseQuery
		$wpdb->delete( ShortsSchema::collections(), array( 'id' => $id ) ); // phpcs:ignore WordPress.DB.DirectDatabaseQuery
	}

	/**
	 * Add a short to a collection (idempotent via UNIQUE key).
	 *
	 * @param int $collection_id Collection id.
	 * @param int $short_id      Short id.
	 */
	public function add_collection_item( int $collection_id, int $short_id ): void {
		global $wpdb;

		$table = ShortsSchema::collection_items();

		$wpdb->query(
			$wpdb->prepare( // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.PreparedSQL.InterpolatedNotPrepared, WordPress.DB.DirectDatabaseQuery
				"INSERT IGNORE INTO {$table} (collection_id, short_id, created_at) VALUES (%d, %d, %s)",
				$collection_id,
				$short_id,
				current_time( 'mysql', true )
			)
		);
	}

	/**
	 * Remove a short from a collection.
	 *
	 * @param int $collection_id Collection id.
	 * @param int $short_id      Short id.
	 */
	public function remove_collection_item( int $collection_id, int $short_id ): void {
		global $wpdb;

		$wpdb->delete( // phpcs:ignore WordPress.DB.DirectDatabaseQuery
			ShortsSchema::collection_items(),
			array(
				'collection_id' => $collection_id,
				'short_id'      => $short_id,
			)
		);
	}

	/**
	 * Fetch visible videos inside a collection.
	 *
	 * @param int $collection_id Collection id.
	 * @param int $viewer        Viewer user id.
	 * @param int $limit         Page size.
	 * @param int $offset        Offset.
	 * @return array{rows: array<int, array<string, mixed>>, has_more: bool}
	 */
	public function collection_items( int $collection_id, int $viewer, int $limit = 21, int $offset = 0 ): array {
		global $wpdb;

		$limit   = $this->page_size( $limit );
		$offset  = max( 0, $offset );
		$shorts  = ShortsSchema::shorts();
		$items   = ShortsSchema::collection_items();
		$visible = $this->shorts->visible_sql( $viewer, 's' );

		$rows = $wpdb->get_results(
			$wpdb->prepare( // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.PreparedSQL.InterpolatedNotPrepared, WordPress.DB.DirectDatabaseQuery
				"SELECT s.* FROM {$shorts} s
				 INNER JOIN {$items} ci ON ci.short_id = s.id AND ci.collection_id = %d
				 WHERE s.published = 1 AND {$visible}
				 ORDER BY ci.created_at DESC, s.id DESC
				 LIMIT %d OFFSET %d",
				$collection_id,
				$limit + 1,
				$offset
			),
			ARRAY_A
		);

		return $this->slice_page( is_array( $rows ) ? $rows : array(), $limit );
	}

	/**
	 * Count visible items per collection in a single batched query.
	 *
	 * @param array<int, int> $collection_ids Collection ids.
	 * @param int             $viewer         Viewer user id.
	 * @return array<int, int> Map of collection_id => visible count.
	 */
	public function collection_item_counts( array $collection_ids, int $viewer ): array {
		global $wpdb;

		$ids = $this->id_list( $collection_ids );
		if ( '' === $ids ) {
			return array();
		}

		$shorts  = ShortsSchema::shorts();
		$items   = ShortsSchema::collection_items();
		$visible = $this->shorts->visible_sql( $viewer, 's' );

		$rows = $wpdb->get_results( // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.PreparedSQL.InterpolatedNotPrepared, WordPress.DB.DirectDatabaseQuery
			"SELECT ci.collection_id, COUNT(*) AS cnt
			 FROM {$items} ci
			 INNER JOIN {$shorts} s ON s.id = ci.short_id AND s.published = 1
			 WHERE ci.collection_id IN ({$ids}) AND {$visible}
			 GROUP BY ci.collection_id",
			ARRAY_A
		);

		$out = array();
		foreach ( is_array( $rows ) ? $rows : array() as $row ) {
			$out[ (int) $row['collection_id'] ] = (int) $row['cnt'];
		}

		return $out;
	}

	/**
	 * Return the subset of given collections that contain a specific short in one query.
	 *
	 * @param array<int, int> $collection_ids Collection ids.
	 * @param int             $short_id       Short id to check.
	 * @return array<int, bool> Map of collection_id => true.
	 */
	public function collection_ids_containing( array $collection_ids, int $short_id ): array {
		global $wpdb;

		if ( $short_id <= 0 ) {
			return array();
		}

		$ids = $this->id_list( $collection_ids );
		if ( '' === $ids ) {
			return array();
		}

		$items = ShortsSchema::collection_items();

		$rows = $wpdb->get_col(
			$wpdb->prepare( // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.PreparedSQL.InterpolatedNotPrepared, WordPress.DB.DirectDatabaseQuery
				"SELECT collection_id FROM {$items}
				 WHERE short_id = %d AND collection_id IN ({$ids})",
				$short_id
			)
		);

		$out = array();
		foreach ( is_array( $rows ) ? $rows : array() as $cid ) {
			$out[ (int) $cid ] = true;
		}

		return $out;
	}

	/* ── Playlists (B7) ──────────────────────────────────────────────── */

	/**
	 * List playlists owned by a user.
	 *
	 * @param int $user_id Owner user id.
	 * @return array<int, array<string, mixed>>
	 */
	public function playlists_by_user( int $user_id ): array {
		global $wpdb;

		$table = ShortsSchema::playlists();
		$rows  = $wpdb->get_results(
			$wpdb->prepare( // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.PreparedSQL.InterpolatedNotPrepared, WordPress.DB.DirectDatabaseQuery
				"SELECT * FROM {$table} WHERE user_id = %d ORDER BY created_at DESC, id DESC",
				$user_id
			),
			ARRAY_A
		);

		return is_array( $rows ) ? $rows : array();
	}

	/**
	 * Fetch a single playlist row.
	 *
	 * @param int $id Playlist id.
	 * @return array<string, mixed>|null
	 */
	public function find_playlist( int $id ): ?array {
		global $wpdb;

		$table = ShortsSchema::playlists();
		$row   = $wpdb->get_row(
			$wpdb->prepare( "SELECT * FROM {$table} WHERE id = %d", $id ), // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.PreparedSQL.InterpolatedNotPrepared, WordPress.DB.DirectDatabaseQuery
			ARRAY_A
		);

		return is_array( $row ) ? $row : null;
	}

	/**
	 * Create a new playlist.
	 *
	 * @param int    $user_id Owner user id.
	 * @param string $name    Playlist name (already validated).
	 * @return int|WP_Error New playlist id.
	 */
	public function create_playlist( int $user_id, string $name ) {
		global $wpdb;

		$inserted = $wpdb->insert( // phpcs:ignore WordPress.DB.DirectDatabaseQuery
			ShortsSchema::playlists(),
			array(
				'user_id'    => $user_id,
				'name'       => $name,
				'created_at' => current_time( 'mysql', true ),
			)
		);

		if ( false === $inserted ) {
			return new WP_Error(
				'PLAYLIST_CREATE_FAILED',
				__( 'Oynatma listesi oluşturulamadı.', 'animeh' ),
				array( 'status' => 500 )
			);
		}

		return (int) $wpdb->insert_id;
	}

	/**
	 * Add or reposition a video in a playlist.
	 *
	 * @param int      $playlist_id Playlist id.
	 * @param int      $short_id    Short id.
	 * @param int|null $position    Explicit non-negative position, or null to append.
	 * @return int Final stored position.
	 */
	public function upsert_playlist_item( int $playlist_id, int $short_id, ?int $position ): int {
		global $wpdb;

		$table = ShortsSchema::playlist_items();

		if ( null === $position || $position < 0 ) {
			$max      = $wpdb->get_var(
				$wpdb->prepare( "SELECT MAX(position) FROM {$table} WHERE playlist_id = %d", $playlist_id ) // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.PreparedSQL.InterpolatedNotPrepared, WordPress.DB.DirectDatabaseQuery
			);
			$position = null === $max ? 0 : ( (int) $max + 1 );
		}

		$existing = $wpdb->get_var(
			$wpdb->prepare( // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.PreparedSQL.InterpolatedNotPrepared, WordPress.DB.DirectDatabaseQuery
				"SELECT id FROM {$table} WHERE playlist_id = %d AND short_id = %d LIMIT 1",
				$playlist_id,
				$short_id
			)
		);

		if ( null !== $existing ) {
			$wpdb->update( // phpcs:ignore WordPress.DB.DirectDatabaseQuery
				$table,
				array( 'position' => $position ),
				array(
					'playlist_id' => $playlist_id,
					'short_id'    => $short_id,
				)
			);

			return $position;
		}

		$wpdb->insert( // phpcs:ignore WordPress.DB.DirectDatabaseQuery
			$table,
			array(
				'playlist_id' => $playlist_id,
				'short_id'    => $short_id,
				'position'    => $position,
				'created_at'  => current_time( 'mysql', true ),
			)
		);

		return $position;
	}

	/**
	 * Remove a video from a playlist.
	 *
	 * @param int $playlist_id Playlist id.
	 * @param int $short_id    Short id.
	 */
	public function remove_playlist_item( int $playlist_id, int $short_id ): void {
		global $wpdb;

		$wpdb->delete( // phpcs:ignore WordPress.DB.DirectDatabaseQuery
			ShortsSchema::playlist_items(),
			array(
				'playlist_id' => $playlist_id,
				'short_id'    => $short_id,
			)
		);
	}

	/**
	 * Fetch visible videos inside a playlist, ordered by position.
	 *
	 * @param int $playlist_id Playlist id.
	 * @param int $viewer      Viewer user id.
	 * @param int $limit       Page size.
	 * @param int $offset      Offset.
	 * @return array{rows: array<int, array<string, mixed>>, has_more: bool}
	 */
	public function playlist_items( int $playlist_id, int $viewer, int $limit = 30, int $offset = 0 ): array {
		global $wpdb;

		$limit   = $this->page_size( $limit );
		$offset  = max( 0, $offset );
		$shorts  = ShortsSchema::shorts();
		$items   = ShortsSchema::playlist_items();
		$visible = $this->shorts->visible_sql( $viewer, 's' );

		$rows = $wpdb->get_results(
			$wpdb->prepare( // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.PreparedSQL.InterpolatedNotPrepared, WordPress.DB.DirectDatabaseQuery
				"SELECT s.*, pi.position AS playlist_position FROM {$shorts} s
				 INNER JOIN {$items} pi ON pi.short_id = s.id AND pi.playlist_id = %d
				 WHERE s.published = 1 AND {$visible}
				 ORDER BY pi.position ASC, pi.id ASC
				 LIMIT %d OFFSET %d",
				$playlist_id,
				$limit + 1,
				$offset
			),
			ARRAY_A
		);

		return $this->slice_page( is_array( $rows ) ? $rows : array(), $limit );
	}

	/**
	 * Count visible items per playlist in a single batched query.
	 *
	 * @param array<int, int> $playlist_ids Playlist ids.
	 * @param int             $viewer       Viewer user id.
	 * @return array<int, int> Map of playlist_id => visible count.
	 */
	public function playlist_item_counts( array $playlist_ids, int $viewer ): array {
		global $wpdb;

		$ids = $this->id_list( $playlist_ids );
		if ( '' === $ids ) {
			return array();
		}

		$shorts  = ShortsSchema::shorts();
		$items   = ShortsSchema::playlist_items();
		$visible = $this->shorts->visible_sql( $viewer, 's' );

		$rows = $wpdb->get_results( // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.PreparedSQL.InterpolatedNotPrepared, WordPress.DB.DirectDatabaseQuery
			"SELECT pi.playlist_id, COUNT(*) AS cnt
			 FROM {$items} pi
			 INNER JOIN {$shorts} s ON s.id = pi.short_id AND s.published = 1
			 WHERE pi.playlist_id IN ({$ids}) AND {$visible}
			 GROUP BY pi.playlist_id",
			ARRAY_A
		);

		$out = array();
		foreach ( is_array( $rows ) ? $rows : array() as $row ) {
			$out[ (int) $row['playlist_id'] ] = (int) $row['cnt'];
		}

		return $out;
	}

	/* ── Profile views (B7) ──────────────────────────────────────────── */

	/**
	 * Record at most one profile visit per viewer per owner per UTC day.
	 *
	 * @param int         $owner_id  Profile owner user id.
	 * @param int         $viewer_id Viewer user id.
	 * @param string|null $day       UTC date `Y-m-d` (defaults to today).
	 * @return string The day stored.
	 */
	public function record_profile_view( int $owner_id, int $viewer_id, ?string $day = null ): string {
		global $wpdb;

		$day   = $day ?? gmdate( 'Y-m-d' );
		$table = ShortsSchema::profile_views();

		$wpdb->query(
			$wpdb->prepare( // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.PreparedSQL.InterpolatedNotPrepared, WordPress.DB.DirectDatabaseQuery
				"INSERT IGNORE INTO {$table} (owner_id, viewer_id, day) VALUES (%d, %d, %s)",
				$owner_id,
				$viewer_id,
				$day
			)
		);

		return $day;
	}

	/**
	 * List recent profile visitors for an owner, newest day first.
	 *
	 * @param int $owner_id Owner user id.
	 * @param int $limit    Page size.
	 * @param int $offset   Offset.
	 * @return array{rows: array<int, array<string, mixed>>, has_more: bool}
	 */
	public function profile_views( int $owner_id, int $limit = 30, int $offset = 0 ): array {
		global $wpdb;

		$limit  = $this->page_size( $limit );
		$offset = max( 0, $offset );
		$table  = ShortsSchema::profile_views();

		$rows = $wpdb->get_results(
			$wpdb->prepare( // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.PreparedSQL.InterpolatedNotPrepared, WordPress.DB.DirectDatabaseQuery
				"SELECT id, owner_id, viewer_id, day FROM {$table}
				 WHERE owner_id = %d
				 ORDER BY day DESC, id DESC
				 LIMIT %d OFFSET %d",
				$owner_id,
				$limit + 1,
				$offset
			),
			ARRAY_A
		);

		return $this->slice_page( is_array( $rows ) ? $rows : array(), $limit );
	}

	/* ── Reports (B6) ────────────────────────────────────────────────── */

	/**
	 * File a report idempotently (one row per reporter per target).
	 *
	 * @param int    $reporter_id Reporter user id.
	 * @param string $target_kind 'short' or 'comment'.
	 * @param int    $target_id   Target row id.
	 * @param string $reason      Validated reason key.
	 * @param string $note        Trimmed, clamped note.
	 * @return array{row: array<string, mixed>, created: bool}
	 */
	public function create_report(
		int $reporter_id,
		string $target_kind,
		int $target_id,
		string $reason,
		string $note
	): array {
		global $wpdb;

		$table = ShortsSchema::reports();

		$existing = $wpdb->get_row(
			$wpdb->prepare( // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.PreparedSQL.InterpolatedNotPrepared, WordPress.DB.DirectDatabaseQuery
				"SELECT * FROM {$table} WHERE reporter_id = %d AND target_kind = %s AND target_id = %d LIMIT 1",
				$reporter_id,
				$target_kind,
				$target_id
			),
			ARRAY_A
		);

		if ( is_array( $existing ) ) {
			return array(
				'row'     => $existing,
				'created' => false,
			);
		}

		$now      = current_time( 'mysql', true );
		$affected = $wpdb->query(
			$wpdb->prepare( // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.PreparedSQL.InterpolatedNotPrepared, WordPress.DB.DirectDatabaseQuery
				"INSERT IGNORE INTO {$table} (reporter_id, target_kind, target_id, reason, note, status, created_at)
				 VALUES (%d, %s, %d, %s, %s, 'open', %s)",
				$reporter_id,
				$target_kind,
				$target_id,
				$reason,
				$note,
				$now
			)
		);

		$row = $wpdb->get_row(
			$wpdb->prepare( // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.PreparedSQL.InterpolatedNotPrepared, WordPress.DB.DirectDatabaseQuery
				"SELECT * FROM {$table} WHERE reporter_id = %d AND target_kind = %s AND target_id = %d LIMIT 1",
				$reporter_id,
				$target_kind,
				$target_id
			),
			ARRAY_A
		);

		return array(
			'row'     => is_array( $row ) ? $row : array(
				'id'          => 0,
				'reporter_id' => $reporter_id,
				'target_kind' => $target_kind,
				'target_id'   => $target_id,
				'reason'      => $reason,
				'note'        => $note,
				'status'      => 'open',
				'created_at'  => $now,
			),
			'created' => (int) $affected > 0,
		);
	}

	/**
	 * Fetch one report by id.
	 *
	 * @param int $id Report id.
	 * @return array<string, mixed>|null
	 */
	public function find_report( int $id ): ?array {
		global $wpdb;

		$table = ShortsSchema::reports();
		$row   = $wpdb->get_row(
			$wpdb->prepare( "SELECT * FROM {$table} WHERE id = %d", $id ), // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.PreparedSQL.InterpolatedNotPrepared, WordPress.DB.DirectDatabaseQuery
			ARRAY_A
		);

		return is_array( $row ) ? $row : null;
	}

	/**
	 * Paginated moderation queue of reports.
	 *
	 * @param string $status 'open', 'dismissed', 'removed', or 'all'.
	 * @param int    $limit  Page size.
	 * @param int    $offset Offset.
	 * @return array{rows: array<int, array<string, mixed>>, total: int, has_more: bool}
	 */
	public function list_reports( string $status = 'open', int $limit = 30, int $offset = 0 ): array {
		global $wpdb;

		$status = self::normalise_report_status( $status );
		$limit  = $this->page_size( $limit );
		$offset = max( 0, $offset );
		$table  = ShortsSchema::reports();

		if ( 'all' === $status ) {
			$rows  = $wpdb->get_results(
				$wpdb->prepare( // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.PreparedSQL.InterpolatedNotPrepared, WordPress.DB.DirectDatabaseQuery
					"SELECT * FROM {$table} ORDER BY created_at DESC, id DESC LIMIT %d OFFSET %d",
					$limit + 1,
					$offset
				),
				ARRAY_A
			);
			$total = (int) $wpdb->get_var( "SELECT COUNT(*) FROM {$table}" ); // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.PreparedSQL.InterpolatedNotPrepared, WordPress.DB.DirectDatabaseQuery
		} else {
			$rows  = $wpdb->get_results(
				$wpdb->prepare( // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.PreparedSQL.InterpolatedNotPrepared, WordPress.DB.DirectDatabaseQuery
					"SELECT * FROM {$table} WHERE status = %s ORDER BY created_at DESC, id DESC LIMIT %d OFFSET %d",
					$status,
					$limit + 1,
					$offset
				),
				ARRAY_A
			);
			$total = (int) $wpdb->get_var(
				$wpdb->prepare( "SELECT COUNT(*) FROM {$table} WHERE status = %s", $status ) // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.PreparedSQL.InterpolatedNotPrepared, WordPress.DB.DirectDatabaseQuery
			);
		}

		$page = $this->slice_page( is_array( $rows ) ? $rows : array(), $limit );

		return array(
			'rows'     => $page['rows'],
			'total'    => $total,
			'has_more' => $page['has_more'],
		);
	}

	/**
	 * Mark one open report as dismissed.
	 *
	 * @param int $id Report id.
	 * @return int Affected rows.
	 */
	public function dismiss_report( int $id ): int {
		global $wpdb;

		$table = ShortsSchema::reports();

		return (int) $wpdb->query(
			$wpdb->prepare( // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.PreparedSQL.InterpolatedNotPrepared, WordPress.DB.DirectDatabaseQuery
				"UPDATE {$table} SET status = 'dismissed' WHERE id = %d AND status = 'open'",
				$id
			)
		);
	}

	/**
	 * Close all open reports targeting a specific video or comment.
	 *
	 * @param string $target_kind 'short' or 'comment'.
	 * @param int    $target_id   Target id.
	 * @param string $status      Closing status ('removed' or 'dismissed').
	 * @return int Affected rows.
	 */
	public function close_open_reports_for_target(
		string $target_kind,
		int $target_id,
		string $status = 'removed'
	): int {
		global $wpdb;

		$table = ShortsSchema::reports();

		return (int) $wpdb->query(
			$wpdb->prepare( // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.PreparedSQL.InterpolatedNotPrepared, WordPress.DB.DirectDatabaseQuery
				"UPDATE {$table} SET status = %s WHERE target_kind = %s AND target_id = %d AND status = 'open'",
				$status,
				$target_kind,
				$target_id
			)
		);
	}

	/**
	 * Batch-fetch minimal short rows for moderator report previews (no visibility filter).
	 *
	 * @param array<int, int> $short_ids Short ids.
	 * @return array<int, array<string, mixed>> Map of short_id => row.
	 */
	public function find_shorts_by_ids( array $short_ids ): array {
		global $wpdb;

		$ids = $this->id_list( $short_ids );
		if ( '' === $ids ) {
			return array();
		}

		$shorts = ShortsSchema::shorts();
		$rows   = $wpdb->get_results( // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.PreparedSQL.InterpolatedNotPrepared, WordPress.DB.DirectDatabaseQuery
			"SELECT id, user_id, slug, description, thumb_key
			 FROM {$shorts}
			 WHERE id IN ({$ids})",
			ARRAY_A
		);

		$out = array();
		foreach ( is_array( $rows ) ? $rows : array() as $row ) {
			$out[ (int) $row['id'] ] = $row;
		}

		return $out;
	}

	/**
	 * Batch-fetch minimal comment rows for moderator report previews.
	 *
	 * @param array<int, int> $comment_ids Comment ids.
	 * @return array<int, array<string, mixed>> Map of comment_id => row.
	 */
	public function find_comments_by_ids( array $comment_ids ): array {
		global $wpdb;

		$ids = $this->id_list( $comment_ids );
		if ( '' === $ids ) {
			return array();
		}

		$comments = ShortsSchema::comments();
		$rows     = $wpdb->get_results( // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.PreparedSQL.InterpolatedNotPrepared, WordPress.DB.DirectDatabaseQuery
			"SELECT id, short_id, user_id, body
			 FROM {$comments}
			 WHERE id IN ({$ids})",
			ARRAY_A
		);

		$out = array();
		foreach ( is_array( $rows ) ? $rows : array() as $row ) {
			$out[ (int) $row['id'] ] = $row;
		}

		return $out;
	}

	/* ── Internals ───────────────────────────────────────────────────── */

	/**
	 * Trim a `$limit + 1` fetch into `rows` + `has_more`.
	 *
	 * @param array<int, array<string, mixed>> $rows  Fetched rows.
	 * @param int                              $limit Requested page size.
	 * @return array{rows: array<int, array<string, mixed>>, has_more: bool}
	 */
	private function slice_page( array $rows, int $limit ): array {
		$has_more = count( $rows ) > $limit;

		return array(
			'rows'     => $has_more ? array_slice( $rows, 0, $limit ) : $rows,
			'has_more' => $has_more,
		);
	}

	/**
	 * Build a safe comma-separated list of unique positive integers.
	 *
	 * @param array<int, int> $ids Raw ids.
	 */
	private function id_list( array $ids ): string {
		$clean = array();

		foreach ( $ids as $id ) {
			$id = (int) $id;
			if ( $id > 0 ) {
				$clean[ $id ] = $id;
			}
		}

		return implode( ',', $clean );
	}

	/**
	 * Clamp page size to `[1, MAX_PER_PAGE]`.
	 *
	 * @param int $limit Requested limit.
	 */
	private function page_size( int $limit ): int {
		return max( 1, min( $limit, self::MAX_PER_PAGE ) );
	}
}
