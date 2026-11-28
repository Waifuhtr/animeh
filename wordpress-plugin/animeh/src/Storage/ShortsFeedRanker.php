<?php
/**
 * Persistence and ranking engine for AnimehTok Phase C (Tasks C1, C2, C3 history).
 *
 * Designed for a 1-core shared host:
 * - Watch event ingestion batches up to 50 events in at most 3 SQL statements.
 * - For You ranking fetches <= 200 candidates in ONE indexed SQL query, runs
 *   only lightweight exploration + creator diversification in PHP, and caches
 *   the ordered list per user for 10 minutes in a transient.
 * - Never references `animeh_history`, `animeh_points` or `animeh_user_lists`.
 *
 * @package Animeh
 */

declare( strict_types = 1 );

namespace Animeh\Storage;

use Animeh\Support\FeedScore;
use WP_Error;

/**
 * Watch events, ranked For You pages, not-interested, keyword filters, feed reset, and watch history.
 */
final class ShortsFeedRanker {

	/** Candidate window in days for the For You ranker. */
	public const CANDIDATE_DAYS = 30;

	/** Maximum candidates pulled from the rank_score index per ranking pass. */
	public const CANDIDATE_LIMIT = 200;

	/** Per-user ranked feed transient TTL in seconds (10 minutes). */
	public const CACHE_TTL = 600;

	/** Transient prefix for cached ranked feeds. */
	private const CACHE_PREFIX = 'animeh_tok_feed_u';

	/** Transient prefix tracking tag-affinity writes to avoid an extra COUNT query on hot batches. */
	private const TAG_WRITE_PREFIX = 'animeh_tok_tagw_u';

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

	/* ── Cache helpers ───────────────────────────────────────────────── */

	/**
	 * Transient key for a viewer's cached ranked feed.
	 *
	 * @param int $viewer Viewer user id (0 when signed out).
	 */
	public static function cache_key( int $viewer ): string {
		return self::CACHE_PREFIX . max( 0, $viewer );
	}

	/**
	 * Clear a viewer's cached ranked feed.
	 *
	 * @param int $viewer Viewer user id.
	 */
	public static function invalidate( int $viewer ): void {
		delete_transient( self::cache_key( $viewer ) );
	}

	/* ── C2: Ranked For You feed ─────────────────────────────────────── */

	/**
	 * Fetch one page of the ranked For You feed for `$viewer`.
	 *
	 * Returns `null` when no candidates exist in the 30-day window so the caller
	 * (`ShortsRepository::for_you()`) can fall back to the legacy ordering rule.
	 *
	 * @param int $viewer Viewer user id (0 when signed out).
	 * @param int $offset Zero-based item offset.
	 * @param int $limit  Page size.
	 * @return array<int, array<string, mixed>>|null
	 */
	public function page( int $viewer, int $offset = 0, int $limit = 10 ): ?array {
		$viewer = max( 0, $viewer );
		$offset = max( 0, $offset );
		$limit  = max( 1, min( ShortsRepository::MAX_PER_PAGE, $limit ) );

		$key    = self::cache_key( $viewer );
		$cached = get_transient( $key );

		if ( is_array( $cached ) && array() !== $cached ) {
			return array_slice( $cached, $offset, $limit );
		}

		$candidates = $this->fetch_candidates( $viewer );
		if ( array() === $candidates ) {
			return null;
		}

		// PHP step: only exploration slot injection + creator diversification.
		$ordered = FeedScore::diversify(
			FeedScore::inject_exploration( $candidates ),
			FeedScore::MAX_SAME_CREATOR_IN_A_ROW,
			'user_id'
		);

		// Strip internal ranking columns so callers see pure `animeh_shorts` rows.
		foreach ( $ordered as &$row ) {
			unset( $row['tag_affinity'], $row['feed_score'] );
		}
		unset( $row );

		set_transient( $key, $ordered, self::CACHE_TTL );

		return array_slice( $ordered, $offset, $limit );
	}

	/**
	 * Single-SQL candidate fetch with visibility, blocks, not-interested,
	 * keyword filters, top-30 tag affinity, and recency decay.
	 *
	 * @param int $viewer Viewer user id (0 when signed out).
	 * @return array<int, array<string, mixed>>
	 */
	private function fetch_candidates( int $viewer ): array {
		global $wpdb;

		$shorts         = ShortsSchema::shorts();
		$tags           = ShortsSchema::tags();
		$blocks         = ShortsSchema::blocks();
		$affinity       = ShortsFeedSchema::tag_affinity();
		$not_interested = ShortsFeedSchema::not_interested();
		$keywords       = ShortsFeedSchema::keyword_filters();

		$now     = gmdate( 'Y-m-d H:i:s' );
		$since   = gmdate( 'Y-m-d H:i:s', time() - ( self::CANDIDATE_DAYS * DAY_IN_SECONDS ) );
		$visible = $this->shorts->visible_sql( $viewer, 's' );

		if ( $viewer <= 0 ) {
			$sql = $wpdb->prepare( // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.PreparedSQL.InterpolatedNotPrepared
				"SELECT
					c.*,
					0 AS tag_affinity,
					(
						CASE
							WHEN c.rank_score >= 0 THEN LN(1 + c.rank_score)
							ELSE -LN(1 + ABS(c.rank_score))
						END
					) * POW(0.5, GREATEST(0, TIMESTAMPDIFF(HOUR, c.created_at, %s)) / 72.0) AS feed_score
				 FROM (
					SELECT s.*
					FROM {$shorts} s
					WHERE s.published = 1
					  AND s.created_at >= %s
					  AND {$visible}
					ORDER BY s.rank_score DESC, s.created_at DESC, s.id DESC
					LIMIT %d
				 ) c
				 ORDER BY feed_score DESC, c.created_at DESC, c.id DESC",
				$now,
				$since,
				self::CANDIDATE_LIMIT
			);

			$rows = $wpdb->get_results( $sql, ARRAY_A ); // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.DirectDatabaseQuery

			return is_array( $rows ) ? $rows : array();
		}

		$sql = $wpdb->prepare( // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.PreparedSQL.InterpolatedNotPrepared
			"SELECT
				c.*,
				COALESCE(aff.tag_affinity, 0) AS tag_affinity,
				(
					(
						CASE
							WHEN c.rank_score >= 0 THEN LN(1 + c.rank_score)
							ELSE -LN(1 + ABS(c.rank_score))
						END
					)
					+ 0.6 * COALESCE(aff.tag_affinity, 0)
				) * POW(0.5, GREATEST(0, TIMESTAMPDIFF(HOUR, c.created_at, %s)) / 72.0) AS feed_score
			 FROM (
				SELECT s.*
				FROM {$shorts} s
				WHERE s.published = 1
				  AND s.created_at >= %s
				  AND {$visible}
				  AND NOT EXISTS (
					SELECT 1 FROM {$blocks} b
					WHERE (b.blocker_id = %d AND b.blocked_id = s.user_id)
					   OR (b.blocker_id = s.user_id AND b.blocked_id = %d)
				  )
				  AND NOT EXISTS (
					SELECT 1 FROM {$not_interested} ni
					WHERE ni.user_id = %d AND ni.short_id = s.id
				  )
				  AND NOT EXISTS (
					SELECT 1 FROM {$keywords} kf
					WHERE kf.user_id = %d
					  AND kf.keyword <> ''
					  AND (
						INSTR(LOWER(s.description), LOWER(kf.keyword)) > 0
						OR INSTR(LOWER(s.cover_text), LOWER(kf.keyword)) > 0
					  )
				  )
				ORDER BY s.rank_score DESC, s.created_at DESC, s.id DESC
				LIMIT %d
			 ) c
			 LEFT JOIN (
				SELECT t.short_id, SUM(ua.score) AS tag_affinity
				FROM {$tags} t
				INNER JOIN (
					SELECT ta.tag_key, ta.score
					FROM {$affinity} ta
					WHERE ta.user_id = %d
					ORDER BY ABS(ta.score) DESC
					LIMIT %d
				) ua ON ua.tag_key = t.tag_key
				GROUP BY t.short_id
			 ) aff ON aff.short_id = c.id
			 ORDER BY feed_score DESC, c.created_at DESC, c.id DESC",
			$now,
			$since,
			$viewer,
			$viewer,
			$viewer,
			$viewer,
			self::CANDIDATE_LIMIT,
			$viewer,
			FeedScore::MAX_TAG_AFFINITY
		);

		$rows = $wpdb->get_results( $sql, ARRAY_A ); // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.DirectDatabaseQuery

		return is_array( $rows ) ? $rows : array();
	}

	/* ── C1: Watch events ingestion & pruning ────────────────────────── */

	/**
	 * Record a batch of up to 50 watch events in at most 3 SQL statements.
	 *
	 * Signed-out callers receive only a single lightweight `view_count` bump.
	 * Signed-in callers execute:
	 * 1. One bulk `INSERT ... ON DUPLICATE KEY UPDATE` into `animeh_short_watch`.
	 * 2. One bulk `UPDATE animeh_shorts SET rank_score = rank_score + CASE id ...`
	 * 3. One bulk `INSERT INTO animeh_short_tag_affinity SELECT ... ON DUPLICATE KEY UPDATE`
	 *
	 * @param int                               $viewer Viewer user id (0 when signed out).
	 * @param array<int, array<string, mixed>>  $events Raw event items.
	 * @param string|null                       $day    Optional UTC `Y-m-d` override for tests.
	 * @return int Number of valid aggregated videos recorded.
	 */
	public function record_events( int $viewer, array $events, ?string $day = null ): int {
		global $wpdb;

		$aggregated = $this->aggregate_events( $events );
		if ( array() === $aggregated ) {
			return 0;
		}

		$shorts = ShortsSchema::shorts();
		$ids    = array_keys( $aggregated );
		$id_sql = implode( ',', $ids );

		if ( $viewer <= 0 ) {
			// Lightweight anonymous view count bump — single query, no watch history or rank manipulation.
			$wpdb->query( // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.PreparedSQL.InterpolatedNotPrepared, WordPress.DB.DirectDatabaseQuery
				"UPDATE {$shorts} SET view_count = view_count + 1 WHERE id IN ({$id_sql}) AND published = 1"
			);

			return count( $aggregated );
		}

		$today = ( null !== $day && 1 === preg_match( '/^\d{4}-\d{2}-\d{2}$/', $day ) )
			? $day
			: gmdate( 'Y-m-d' );
		$now   = current_time( 'mysql', true );

		// Query 1: Bulk upsert into shorts_watch.
		$watch        = ShortsFeedSchema::watch();
		$placeholders = array();
		$params       = array();

		foreach ( $aggregated as $short_id => $item ) {
			$placeholders[] = '(%d, %d, %d, %d, %d, %d, %s, %s)';
			$params[]       = $short_id;
			$params[]       = $viewer;
			$params[]       = $item['watch_ms'];
			$params[]       = $item['loops'];
			$params[]       = $item['completed'] ? 1 : 0;
			$params[]       = $item['skipped'] ? 1 : 0;
			$params[]       = $today;
			$params[]       = $now;
		}

		$values_sql = implode( ', ', $placeholders );
		$wpdb->query(
			$wpdb->prepare( // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.PreparedSQL.InterpolatedNotPrepared, WordPress.DB.DirectDatabaseQuery
				"INSERT INTO {$watch} (short_id, user_id, watch_ms, loops, completed, skipped, day, updated_at)
				 VALUES {$values_sql}
				 ON DUPLICATE KEY UPDATE
					watch_ms = watch_ms + VALUES(watch_ms),
					loops = loops + VALUES(loops),
					completed = CASE WHEN completed = 1 OR VALUES(completed) = 1 THEN 1 ELSE 0 END,
					skipped = CASE WHEN completed = 1 OR VALUES(completed) = 1 THEN 0 WHEN skipped = 0 OR VALUES(skipped) = 0 THEN 0 ELSE 1 END,
					updated_at = VALUES(updated_at)",
				$params
			)
		);

		// Collect non-zero score deltas for Query 2 (rank_score) and Query 3 (tag_affinity).
		$deltas = array();
		foreach ( $aggregated as $short_id => $item ) {
			if ( 0.0 !== (float) $item['delta'] ) {
				$deltas[ $short_id ] = (float) $item['delta'];
			}
		}

		if ( array() === $deltas ) {
			return count( $aggregated );
		}

		// Query 2: Incremental bulk UPDATE of shorts.rank_score.
		$when_parts  = array();
		$when_params = array();
		foreach ( $deltas as $short_id => $delta ) {
			$when_parts[]  = 'WHEN %d THEN %f';
			$when_params[] = $short_id;
			$when_params[] = $delta;
		}

		$case_sql   = implode( ' ', $when_parts );
		$delta_ids  = implode( ',', array_keys( $deltas ) );

		$wpdb->query(
			$wpdb->prepare( // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.PreparedSQL.InterpolatedNotPrepared, WordPress.DB.DirectDatabaseQuery
				"UPDATE {$shorts}
				 SET rank_score = rank_score + CASE id {$case_sql} ELSE 0 END
				 WHERE id IN ({$delta_ids})",
				$when_params
			)
		);

		// Query 3: Bulk tag_affinity upsert for all tags belonging to the watched videos.
		$tags       = ShortsSchema::tags();
		$affinity   = ShortsFeedSchema::tag_affinity();
		$tag_params = array_merge(
			array( $viewer ),
			$when_params,
			array( $now ),
			$when_params
		);

		$affected = $wpdb->query(
			$wpdb->prepare( // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.PreparedSQL.InterpolatedNotPrepared, WordPress.DB.DirectDatabaseQuery
				"INSERT INTO {$affinity} (user_id, tag_key, score, updated_at)
				 SELECT %d, t.tag_key, SUM(CASE t.short_id {$case_sql} ELSE 0 END), %s
				 FROM {$tags} t
				 WHERE t.short_id IN ({$delta_ids})
				 GROUP BY t.tag_key
				 HAVING SUM(CASE t.short_id {$case_sql} ELSE 0 END) <> 0
				 ON DUPLICATE KEY UPDATE
					score = score + VALUES(score),
					updated_at = VALUES(updated_at)",
				$tag_params
			)
		);

		// Only run the top-30 trim once cumulative tag writes for this user cross 30,
		// keeping normal batches strictly within 3 queries.
		$touched = max( 0, (int) $affected );
		if ( $touched > 0 ) {
			$w_key   = self::TAG_WRITE_PREFIX . $viewer;
			$written = (int) get_transient( $w_key ) + $touched;
			if ( $written > FeedScore::MAX_TAG_AFFINITY ) {
				$this->prune_tag_affinity( $viewer );
				set_transient( $w_key, FeedScore::MAX_TAG_AFFINITY, DAY_IN_SECONDS );
			} else {
				set_transient( $w_key, $written, DAY_IN_SECONDS );
			}
		}

		return count( $aggregated );
	}

	/**
	 * Keep only the strongest 30 tag affinities (by `ABS(score)`) for a user.
	 *
	 * @param int $user_id User id.
	 * @return int Rows deleted.
	 */
	public function prune_tag_affinity( int $user_id ): int {
		global $wpdb;

		if ( $user_id <= 0 ) {
			return 0;
		}

		$table = ShortsFeedSchema::tag_affinity();

		// Wrapped derived table avoids MySQL's "You can't specify target table for update in FROM clause".
		return (int) $wpdb->query(
			$wpdb->prepare( // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.PreparedSQL.InterpolatedNotPrepared, WordPress.DB.DirectDatabaseQuery
				"DELETE FROM {$table}
				 WHERE user_id = %d
				   AND id NOT IN (
					SELECT keep_id FROM (
						SELECT id AS keep_id
						FROM {$table}
						WHERE user_id = %d
						ORDER BY ABS(score) DESC, updated_at DESC, id DESC
						LIMIT %d
					) k
				   )",
				$user_id,
				$user_id,
				FeedScore::MAX_TAG_AFFINITY
			)
		);
	}

	/**
	 * Prune watch history older than 180 days. Hooked onto {@see \Animeh\Plugin::CLEANUP_HOOK}.
	 *
	 * @param int $days Retention window in days (default 180).
	 * @return int Rows removed.
	 */
	public static function prune_watch( int $days = FeedScore::WATCH_RETENTION_DAYS ): int {
		global $wpdb;

		$days   = max( 1, $days );
		$cutoff = gmdate( 'Y-m-d', time() - ( $days * DAY_IN_SECONDS ) );
		$watch  = ShortsFeedSchema::watch();

		return (int) $wpdb->query(
			$wpdb->prepare( // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.PreparedSQL.InterpolatedNotPrepared, WordPress.DB.DirectDatabaseQuery
				"DELETE FROM {$watch} WHERE day < %s",
				$cutoff
			)
		);
	}

	/* ── C2: Not Interested, Keyword Filters, Feed Reset ─────────────── */

	/**
	 * Mark a video as "Not Interested" for `$viewer`:
	 * - Inserts idempotently into `animeh_short_not_interested`.
	 * - On first mark, applies `-10` to `animeh_shorts.rank_score` and `-10` to
	 *   the viewer's tag affinity for every tag on that video (trimmed to 30).
	 * - Always invalidates the viewer's 10-minute feed transient.
	 *
	 * @param int $viewer   Viewer user id.
	 * @param int $short_id Video id.
	 * @return bool True if newly marked, false if already marked.
	 */
	public function mark_not_interested( int $viewer, int $short_id ): bool {
		global $wpdb;

		$ni    = ShortsFeedSchema::not_interested();
		$now   = current_time( 'mysql', true );
		$added = (int) $wpdb->query(
			$wpdb->prepare( // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.PreparedSQL.InterpolatedNotPrepared, WordPress.DB.DirectDatabaseQuery
				"INSERT IGNORE INTO {$ni} (user_id, short_id, created_at) VALUES (%d, %d, %s)",
				$viewer,
				$short_id,
				$now
			)
		);

		if ( $added > 0 ) {
			$shorts   = ShortsSchema::shorts();
			$tags     = ShortsSchema::tags();
			$affinity = ShortsFeedSchema::tag_affinity();
			$penalty  = FeedScore::WEIGHT_NOT_INTERESTED;

			$wpdb->query(
				$wpdb->prepare( // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.PreparedSQL.InterpolatedNotPrepared, WordPress.DB.DirectDatabaseQuery
					"UPDATE {$shorts} SET rank_score = rank_score + %f WHERE id = %d",
					$penalty,
					$short_id
				)
			);

			$wpdb->query(
				$wpdb->prepare( // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.PreparedSQL.InterpolatedNotPrepared, WordPress.DB.DirectDatabaseQuery
					"INSERT INTO {$affinity} (user_id, tag_key, score, updated_at)
					 SELECT %d, t.tag_key, %f, %s
					 FROM {$tags} t
					 WHERE t.short_id = %d
					 ON DUPLICATE KEY UPDATE
						score = score + VALUES(score),
						updated_at = VALUES(updated_at)",
					$viewer,
					$penalty,
					$now,
					$short_id
				)
			);

			$this->prune_tag_affinity( $viewer );
		}

		self::invalidate( $viewer );

		return $added > 0;
	}

	/**
	 * List a user's keyword filters, newest first.
	 *
	 * @param int $viewer Viewer user id.
	 * @return array<int, array<string, mixed>>
	 */
	public function keyword_filters( int $viewer ): array {
		global $wpdb;

		$table = ShortsFeedSchema::keyword_filters();
		$rows  = $wpdb->get_results(
			$wpdb->prepare( // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.PreparedSQL.InterpolatedNotPrepared, WordPress.DB.DirectDatabaseQuery
				"SELECT id, keyword, created_at FROM {$table} WHERE user_id = %d ORDER BY created_at DESC, id DESC",
				$viewer
			),
			ARRAY_A
		);

		return is_array( $rows ) ? $rows : array();
	}

	/**
	 * Add a keyword filter for `$viewer` (up to 50 x 40 chars).
	 *
	 * Idempotent: adding an already-present keyword returns the existing row
	 * without consuming a new slot.
	 *
	 * @param int    $viewer  Viewer user id.
	 * @param string $keyword Validated, normalised keyword.
	 * @return array{row: array<string, mixed>, created: bool}|WP_Error
	 */
	public function add_keyword_filter( int $viewer, string $keyword ) {
		global $wpdb;

		$table    = ShortsFeedSchema::keyword_filters();
		$existing = $wpdb->get_row(
			$wpdb->prepare( // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.PreparedSQL.InterpolatedNotPrepared, WordPress.DB.DirectDatabaseQuery
				"SELECT id, keyword, created_at FROM {$table} WHERE user_id = %d AND keyword = %s LIMIT 1",
				$viewer,
				$keyword
			),
			ARRAY_A
		);

		if ( is_array( $existing ) ) {
			return array(
				'row'     => $existing,
				'created' => false,
			);
		}

		$count = (int) $wpdb->get_var(
			$wpdb->prepare( // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.PreparedSQL.InterpolatedNotPrepared, WordPress.DB.DirectDatabaseQuery
				"SELECT COUNT(*) FROM {$table} WHERE user_id = %d",
				$viewer
			)
		);

		if ( $count >= FeedScore::MAX_KEYWORD_FILTERS ) {
			return new WP_Error(
				'KEYWORD_LIMIT',
				__( 'En fazla 50 anahtar kelime filtresi ekleyebilirsin.', 'animeh' ),
				array( 'status' => 409 )
			);
		}

		$now      = current_time( 'mysql', true );
		$inserted = $wpdb->insert( // phpcs:ignore WordPress.DB.DirectDatabaseQuery
			$table,
			array(
				'user_id'    => $viewer,
				'keyword'    => $keyword,
				'created_at' => $now,
			)
		);

		if ( false === $inserted ) {
			return new WP_Error(
				'KEYWORD_CREATE_FAILED',
				__( 'Anahtar kelime filtresi kaydedilemedi.', 'animeh' ),
				array( 'status' => 500 )
			);
		}

		self::invalidate( $viewer );

		return array(
			'row'     => array(
				'id'         => (int) $wpdb->insert_id,
				'keyword'    => $keyword,
				'created_at' => $now,
			),
			'created' => true,
		);
	}

	/**
	 * Delete a keyword filter by id or by keyword string.
	 *
	 * @param int         $viewer  Viewer user id.
	 * @param int|null    $id      Filter row id.
	 * @param string|null $keyword Normalised keyword string.
	 * @return int Rows deleted.
	 */
	public function delete_keyword_filter( int $viewer, ?int $id = null, ?string $keyword = null ): int {
		global $wpdb;

		$table = ShortsFeedSchema::keyword_filters();

		if ( null !== $id && $id > 0 ) {
			$deleted = (int) $wpdb->delete( // phpcs:ignore WordPress.DB.DirectDatabaseQuery
				$table,
				array(
					'id'      => $id,
					'user_id' => $viewer,
				)
			);
		} elseif ( null !== $keyword && '' !== $keyword ) {
			$deleted = (int) $wpdb->delete( // phpcs:ignore WordPress.DB.DirectDatabaseQuery
				$table,
				array(
					'user_id' => $viewer,
					'keyword' => $keyword,
				)
			);
		} else {
			return 0;
		}

		self::invalidate( $viewer );

		return $deleted;
	}

	/**
	 * Reset a viewer's personalised feed: clears tag affinities, not-interested
	 * marks, and the cached ranked feed transient.
	 *
	 * @param int $viewer Viewer user id.
	 */
	public function reset_feed( int $viewer ): void {
		global $wpdb;

		$wpdb->delete( ShortsFeedSchema::tag_affinity(), array( 'user_id' => $viewer ) ); // phpcs:ignore WordPress.DB.DirectDatabaseQuery
		$wpdb->delete( ShortsFeedSchema::not_interested(), array( 'user_id' => $viewer ) ); // phpcs:ignore WordPress.DB.DirectDatabaseQuery

		self::invalidate( $viewer );
		delete_transient( self::TAG_WRITE_PREFIX . $viewer );
	}

	/* ── C3: Watch history ───────────────────────────────────────────── */

	/**
	 * Fetch visible videos from the viewer's watch history, newest day first.
	 *
	 * Each video appears once at its most recent watched day. Fetches
	 * `$limit + 1` rows so callers can compute `has_more`.
	 *
	 * @param int $viewer Viewer user id.
	 * @param int $limit  Page size.
	 * @param int $offset Zero-based offset.
	 * @return array{rows: array<int, array<string, mixed>>, has_more: bool}
	 */
	public function watch_history( int $viewer, int $limit = 21, int $offset = 0 ): array {
		global $wpdb;

		if ( $viewer <= 0 ) {
			return array(
				'rows'     => array(),
				'has_more' => false,
			);
		}

		$limit   = max( 1, min( ShortsRepository::MAX_PER_PAGE, $limit ) );
		$offset  = max( 0, $offset );
		$watch   = ShortsFeedSchema::watch();
		$shorts  = ShortsSchema::shorts();
		$visible = $this->shorts->visible_sql( $viewer, 's' );

		$rows = $wpdb->get_results(
			$wpdb->prepare( // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.PreparedSQL.InterpolatedNotPrepared, WordPress.DB.DirectDatabaseQuery
				"SELECT s.*
				 FROM (
					SELECT w.short_id,
					       MAX(w.day) AS last_day,
					       MAX(w.updated_at) AS last_watched,
					       MAX(w.id) AS last_id
					FROM {$watch} w
					WHERE w.user_id = %d
					GROUP BY w.short_id
				 ) h
				 INNER JOIN {$shorts} s ON s.id = h.short_id AND s.published = 1
				 WHERE {$visible}
				 ORDER BY h.last_day DESC, h.last_watched DESC, h.last_id DESC
				 LIMIT %d OFFSET %d",
				$viewer,
				$limit + 1,
				$offset
			),
			ARRAY_A
		);

		$rows     = is_array( $rows ) ? $rows : array();
		$has_more = count( $rows ) > $limit;

		return array(
			'rows'     => $has_more ? array_slice( $rows, 0, $limit ) : $rows,
			'has_more' => $has_more,
		);
	}

	/**
	 * Delete all watch history rows for `$viewer`.
	 *
	 * @param int $viewer Viewer user id.
	 * @return int Rows deleted.
	 */
	public function clear_watch_history( int $viewer ): int {
		global $wpdb;

		if ( $viewer <= 0 ) {
			return 0;
		}

		return (int) $wpdb->delete( // phpcs:ignore WordPress.DB.DirectDatabaseQuery
			ShortsFeedSchema::watch(),
			array( 'user_id' => $viewer )
		);
	}

	/* ── Internals ───────────────────────────────────────────────────── */

	/**
	 * Sanitize and merge duplicate `short_id` entries within one event batch.
	 *
	 * @param array<int, array<string, mixed>> $events Raw events.
	 * @return array<int, array{watch_ms: int, loops: int, completed: bool, skipped: bool, delta: float}>
	 */
	private function aggregate_events( array $events ): array {
		$out = array();

		foreach ( $events as $raw ) {
			if ( ! is_array( $raw ) ) {
				continue;
			}

			$short_id = (int) ( $raw['short_id'] ?? 0 );
			if ( $short_id <= 0 ) {
				continue;
			}

			$watched_ms  = max( 0, min( 3600000, (int) ( $raw['watched_ms'] ?? 0 ) ) );
			$duration_ms = max( 0, min( 3600000, (int) ( $raw['duration_ms'] ?? 0 ) ) );
			$loops       = max( 0, min( 100, (int) ( $raw['loops'] ?? 0 ) ) );

			$flags = FeedScore::watch_flags( $watched_ms, $duration_ms, $loops );
			$delta = FeedScore::event_delta( $watched_ms, $duration_ms, $loops );

			if ( ! isset( $out[ $short_id ] ) ) {
				$out[ $short_id ] = array(
					'watch_ms'  => $watched_ms,
					'loops'     => $loops,
					'completed' => $flags['completed'],
					'skipped'   => $flags['skipped'],
					'delta'     => $delta,
				);
			} else {
				$completed = $out[ $short_id ]['completed'] || $flags['completed'];
				$skipped   = ! $completed && ( $out[ $short_id ]['skipped'] && $flags['skipped'] );

				$out[ $short_id ]['watch_ms'] += $watched_ms;
				$out[ $short_id ]['loops']    += $loops;
				$out[ $short_id ]['completed'] = $completed;
				$out[ $short_id ]['skipped']   = $skipped;
				$out[ $short_id ]['delta']    += $delta;
			}
		}

		return $out;
	}
}
