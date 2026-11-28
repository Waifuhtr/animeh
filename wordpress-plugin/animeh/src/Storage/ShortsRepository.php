<?php
/**
 * Reads and writes AnimehTok.
 *
 * Everything that touches `$wpdb` for shorts, their tags, likes, saves,
 * comments, sounds, follows and views lives here.
 *
 * Two rules this file keeps, because they are the whole reason AnimehTok has
 * its own tables rather than riding on the catalog's:
 *
 * 1. Nothing here writes to `animeh_history`, `animeh_points` or anything a
 *    leaderboard reads. Watching shorts earns nothing and counts toward
 *    nothing, so there is no reason to leave one running at a wall.
 * 2. Counters live on the row. A feed page is twenty videos, and a COUNT per
 *    video per request is the query that makes the feed unusable at the exact
 *    moment it starts working.
 *
 * @package Animeh
 */

declare( strict_types = 1 );

namespace Animeh\Storage;

use Animeh\Support\Hashtag;
use Animeh\Support\Mention;
use Animeh\Support\ShortPrivacy;
use Animeh\Support\StorageKey;
use WP_Error;

/**
 * AnimehTok persistence.
 */
final class ShortsRepository {

	/** Keep the whole frame; the feed letterboxes what does not fit. */
	public const FIT_ORIGINAL = 'original';

	/** Cover the screen; the feed crops whatever hangs over the edge. */
	public const FIT_FILL = 'fill';

	/**
	 * How long a video counts as new, in seconds.
	 *
	 * Three days. Inside it a video sits in front of everything older
	 * regardless of its numbers, which is the only way a first upload is ever
	 * seen at all: a feed sorted purely by popularity is a feed where nothing
	 * new can become popular, because nothing new is ever shown.
	 */
	private const FRESH_SECONDS = 3 * 86400;

	/**
	 * What makes one video rank above another.
	 *
	 * Views first, because that is the question the feed is answering: the
	 * more a video is watched the more it is offered. The rest are weighted
	 * above a view because they cost more to give — a view is a thumb that did
	 * not move, a like is a decision, a comment is a sentence — so one of them
	 * is worth several views rather than one.
	 *
	 * Linear and written out rather than a logarithm: every database this runs
	 * on can add, and a formula anybody can read is one anybody can argue with.
	 */
	private const SCORE = 's.view_count + s.like_count * 4 + s.save_count * 6 + s.comment_count * 8';

	/**
	 * Largest page any listing returns.
	 */
	public const MAX_PER_PAGE = 30;

	/**
	 * How long a "seen" row keeps a video out of the For You feed.
	 *
	 * Thirty days, then it can come round again. Kept rather than deleted on
	 * sight so the feed does not loop on a small catalogue, and pruned rather
	 * than kept forever so the table does not outgrow the videos it describes.
	 */
	private const SEEN_DAYS = 30;

	/* ── Videos ──────────────────────────────────────────────────────── */

	/**
	 * Insert a video and index its tags.
	 *
	 * @param array<string, mixed> $data Column values.
	 * @return int|WP_Error The new id.
	 */
	public function create( array $data ) {
		global $wpdb;

		$now         = current_time( 'mysql', true );
		$description = (string) ( $data['description'] ?? '' );

		$row = array(
			'user_id'     => (int) ( $data['user_id'] ?? 0 ),
			'slug'        => (string) ( $data['slug'] ?? '' ),
			'description' => $description,
			'storage_key' => (string) ( $data['storage_key'] ?? '' ),
			'thumb_key'   => (string) ( $data['thumb_key'] ?? '' ),
			'sound_id'    => (int) ( $data['sound_id'] ?? 0 ),
			'duration_ms' => (int) ( $data['duration_ms'] ?? 0 ),
			'width'       => (int) ( $data['width'] ?? 0 ),
			'height'      => (int) ( $data['height'] ?? 0 ),
			'size_bytes'  => (int) ( $data['size_bytes'] ?? 0 ),
			'mime'        => (string) ( $data['mime'] ?? 'video/mp4' ),
			'fit_mode'    => self::fit_mode( $data['fit_mode'] ?? '' ),
			'published'   => empty( $data['published'] ) ? 0 : 1,
			'adult'       => empty( $data['adult'] ) ? 0 : 1,
			'privacy'     => ShortPrivacy::sanitize( $data['privacy'] ?? '' ),
			'allow_comments' => ShortPrivacy::flag( $data['allow_comments'] ?? true ) ? 1 : 0,
			'allow_stitch'   => ShortPrivacy::flag( $data['allow_stitch'] ?? true ) ? 1 : 0,
			'allow_download' => ShortPrivacy::flag( $data['allow_download'] ?? true ) ? 1 : 0,
			'cover_text'  => (string) ( $data['cover_text'] ?? '' ),
			'stitch_of'   => (int) ( $data['stitch_of'] ?? 0 ),
			'created_at'  => $now,
		);

		if ( isset( $data['publish_at'] ) && '' !== (string) $data['publish_at'] ) {
			$row['publish_at'] = (string) $data['publish_at'];
		}

		$inserted = $wpdb->insert( ShortsSchema::shorts(), $row ); // phpcs:ignore WordPress.DB.DirectDatabaseQuery
		if ( false === $inserted ) {
			return new WP_Error(
				'animeh_short_insert_failed',
				'' !== (string) $wpdb->last_error ? (string) $wpdb->last_error : __( 'Video kaydedilemedi.', 'animeh' ),
				array( 'status' => 500 )
			);
		}

		$id = (int) $wpdb->insert_id;

		$this->sync_tags( $id, $description );

		return $id;
	}

	/**
	 * Fold a fit mode down to one the column recognises.
	 *
	 * A whitelist rather than a sanitiser: anything unexpected becomes
	 * 'original', which shows the whole frame. The failure mode of guessing
	 * wrong here is a video with its sides cut off, so the safe default is the
	 * one that cuts nothing.
	 *
	 * @param mixed $value Whatever arrived.
	 */
	public static function fit_mode( $value ): string {
		return self::FIT_FILL === $value ? self::FIT_FILL : self::FIT_ORIGINAL;
	}

	/**
	 * How many videos an account has published since a moment.
	 *
	 * @param int    $user_id Account.
	 * @param string $since   UTC datetime, `Y-m-d H:i:s`.
	 */
	public function count_since( int $user_id, string $since ): int {
		global $wpdb;

		return (int) $wpdb->get_var(
			$wpdb->prepare(
				'SELECT COUNT(*) FROM ' . ShortsSchema::shorts() . ' WHERE user_id = %d AND created_at >= %s', // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared
				$user_id,
				$since
			)
		); // phpcs:ignore WordPress.DB.DirectDatabaseQuery
	}

	/**
	 * One video by id, if this viewer is allowed to see it.
	 *
	 * @param int $id     Short id.
	 * @param int $viewer Viewer, 0 when signed out.
	 * @return array<string, mixed>|null
	 */
	public function find( int $id, int $viewer = 0 ): ?array {
		global $wpdb;

		$row = $wpdb->get_row(
			$wpdb->prepare( 'SELECT * FROM ' . ShortsSchema::shorts() . ' WHERE id = %d', $id ), // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.DirectDatabaseQuery
			ARRAY_A
		);

		if ( ! is_array( $row ) ) {
			return null;
		}

		return $this->visible_to( $row, $viewer ) ? $row : null;
	}

	/**
	 * Would this viewer be shown the video?
	 *
	 * A scheduled video is the creator's until its time comes; after that the
	 * privacy column decides. The creator always sees their own.
	 *
	 * @param array<string, mixed> $row    Video row.
	 * @param int                  $viewer Viewer, 0 when signed out.
	 */
	public function visible_to( array $row, int $viewer ): bool {
		$owner = (int) ( $row['user_id'] ?? 0 );

		// The owner can always open their own video — including one scheduled
		// for later, which is how a creator previews a draft. This matches
		// visible_sql, which carries the same `OR user_id = viewer` clause.
		if ( $viewer > 0 && $owner === $viewer ) {
			return true;
		}

		// A block survives everything else: even a public video is gone for
		// the pair.
		if ( $viewer > 0 && $this->blocked_between( $viewer, $owner ) ) {
			return false;
		}

		if ( ! ShortPrivacy::due( isset( $row['publish_at'] ) ? (string) $row['publish_at'] : null ) ) {
			return false;
		}

		return ShortPrivacy::can_view(
			$row['privacy'] ?? '',
			$owner,
			$viewer,
			$viewer > 0 && $this->are_friends( $viewer, $owner )
		);
	}

	/**
	 * Does the viewer follow the creator?
	 *
	 * @param int $viewer  Viewer.
	 * @param int $creator Creator.
	 */
	public function is_following( int $viewer, int $creator ): bool {
		global $wpdb;

		if ( $viewer <= 0 || $creator <= 0 || $viewer === $creator ) {
			return false;
		}

		return (bool) $wpdb->get_var(
			$wpdb->prepare(
				'SELECT 1 FROM ' . ShortsSchema::follows() . ' WHERE follower_id = %d AND target_id = %d LIMIT 1', // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared
				$viewer,
				$creator
			)
		); // phpcs:ignore WordPress.DB.DirectDatabaseQuery
	}

	/**
	 * Do these two follow each other?
	 *
	 * "Friends" is mutual: following alone does not open a friends-only video,
	 * which is the plan's rule and the reason this is two lookups, not one.
	 *
	 * @param int $a One account.
	 * @param int $b The other.
	 */
	public function are_friends( int $a, int $b ): bool {
		if ( $a <= 0 || $b <= 0 || $a === $b ) {
			return false;
		}

		return $this->is_following( $a, $b ) && $this->is_following( $b, $a );
	}

	/**
	 * The SQL that hides what this viewer may not see.
	 *
	 * Used by the listings so a private video never reaches the page in the
	 * first place, rather than being fetched and thrown away. Every value in
	 * the string is an integer or a timestamp this method produced.
	 *
	 * @param int    $viewer Viewer, 0 when signed out.
	 * @param string $alias  Table alias used in the query.
	 */
	public function visible_sql( int $viewer, string $alias = 's' ): string {
		$viewer = max( 0, $viewer );
		$now    = gmdate( 'Y-m-d H:i:s' );

		// Rows written before the plan's three names still say 'public' or
		// 'followers'; they mean the same thing and must stay visible.
		$public = "( {$alias}.privacy IN ( 'everyone', 'public' )";

		$own = $viewer > 0 ? " OR {$alias}.user_id = {$viewer}" : '';
		$friends = '';

		// Friends means mutual: the viewer follows the creator AND the creator
		// follows the viewer. One-directional follow does not open the video,
		// which is what can_view() decides too.
		if ( $viewer > 0 ) {
			$follows = ShortsSchema::follows();
			$friends = " OR ( {$alias}.privacy IN ( 'friends', 'followers' )";
			$friends .= " AND EXISTS ( SELECT 1 FROM {$follows} f1 WHERE f1.follower_id = {$viewer} AND f1.target_id = {$alias}.user_id )";
			$friends .= " AND EXISTS ( SELECT 1 FROM {$follows} f2 WHERE f2.follower_id = {$alias}.user_id AND f2.target_id = {$viewer} ) )";
		}

		// A block hides the pair from each other in lists as well as on the
		// video itself, so every listing built on this condition inherits it.
		$unblocked = '';

		if ( $viewer > 0 ) {
			$blocks    = ShortsSchema::blocks();
			$unblocked = " AND {$alias}.user_id NOT IN ( SELECT b.blocked_id FROM {$blocks} b WHERE b.blocker_id = {$viewer} )"
				. " AND {$alias}.user_id NOT IN ( SELECT b.blocker_id FROM {$blocks} b WHERE b.blocked_id = {$viewer} )";
		}

		return "{$public}{$own}{$friends} ){$unblocked}"
			. " AND ( {$alias}.publish_at IS NULL OR {$alias}.publish_at <= '{$now}' OR {$alias}.user_id = {$viewer} )";
	}

	/**
	 * Set the caption, re-indexing its tags.
	 *
	 * @param int    $id          Short id.
	 * @param string $description New caption.
	 */
	public function set_description( int $id, string $description ): void {
		global $wpdb;

		$wpdb->update( // phpcs:ignore WordPress.DB.DirectDatabaseQuery
			ShortsSchema::shorts(),
			array( 'description' => $description ),
			array( 'id' => $id )
		);

		$this->sync_tags( $id, $description );
	}

	/**
	 * Store the settings the creator controls after posting.
	 *
	 * Only the keys that were sent change: a client that edits the caption
	 * cannot flip a video from private to public by leaving a field out.
	 *
	 * @param int                  $id   Short id.
	 * @param array<string, mixed> $data Raw values from the request.
	 */
	public function set_settings( int $id, array $data ): void {
		global $wpdb;

		$row = array();

		if ( array_key_exists( 'privacy', $data ) ) {
			$row['privacy'] = ShortPrivacy::sanitize( $data['privacy'] );
		}

		foreach ( array( 'allow_comments', 'allow_stitch', 'allow_download' ) as $flag ) {
			if ( array_key_exists( $flag, $data ) ) {
				$row[ $flag ] = ShortPrivacy::flag( $data[ $flag ] ) ? 1 : 0;
			}
		}

		if ( array_key_exists( 'cover_text', $data ) ) {
			$row['cover_text'] = mb_substr( (string) $data['cover_text'], 0, 191 );
		}

		if ( array_key_exists( 'publish_at', $data ) ) {
			$raw = trim( (string) $data['publish_at'] );
			$when = '' === $raw ? false : strtotime( $raw . ' UTC' );

			// An unreadable date clears the schedule rather than publishing by
			// accident on the next request.
			$row['publish_at'] = false === $when ? null : gmdate( 'Y-m-d H:i:s', $when );
		}

		if ( array() === $row ) {
			return;
		}

		$wpdb->update( // phpcs:ignore WordPress.DB.DirectDatabaseQuery
			ShortsSchema::shorts(),
			$row,
			array( 'id' => $id )
		);
	}

	/**
	 * Delete a video and everything hanging off it.
	 *
	 * The stored objects are the caller's to remove: this class does not know
	 * about buckets, and a delete that half-succeeds is easier to reason about
	 * when the two halves are in one place up the stack.
	 *
	 * @param int $id Short id.
	 */
	public function delete( int $id ): void {
		global $wpdb;

		foreach (
			array(
				ShortsSchema::tags()             => 'short_id',
				ShortsSchema::likes()            => 'short_id',
				ShortsSchema::saves()            => 'short_id',
				ShortsSchema::views()            => 'short_id',
				ShortsSchema::reposts()          => 'short_id',
				ShortsSchema::collection_items() => 'short_id',
				ShortsSchema::playlist_items()   => 'short_id',
				ShortsSchema::mentions()         => 'short_id',
			) as $table => $column
		) {
			$wpdb->delete( $table, array( $column => $id ) ); // phpcs:ignore WordPress.DB.DirectDatabaseQuery
		}

		// A report against the video has nothing left to point at; the ones
		// against its comments go with the comments below.
		$wpdb->delete( // phpcs:ignore WordPress.DB.DirectDatabaseQuery
			ShortsSchema::reports(),
			array(
				'target_kind' => 'short',
				'target_id'   => $id,
			)
		);

		// Videos stitched from this one lose the link but keep their bytes.
		$wpdb->query( // phpcs:ignore WordPress.DB.DirectDatabaseQuery, WordPress.DB.PreparedSQL.InterpolatedNotPrepared
			$wpdb->prepare( 'UPDATE ' . ShortsSchema::shorts() . ' SET stitch_of = 0 WHERE stitch_of = %d', $id )
		);

		// Comment likes point at comments, not at the video, so they have to go
		// first and by id.
		$comment_ids = $wpdb->get_col(
			$wpdb->prepare( 'SELECT id FROM ' . ShortsSchema::comments() . ' WHERE short_id = %d', $id ) // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.DirectDatabaseQuery
		);

		foreach ( (array) $comment_ids as $comment_id ) {
			$wpdb->delete( ShortsSchema::comment_likes(), array( 'comment_id' => (int) $comment_id ) ); // phpcs:ignore WordPress.DB.DirectDatabaseQuery
			$wpdb->delete( ShortsSchema::comment_dislikes(), array( 'comment_id' => (int) $comment_id ) ); // phpcs:ignore WordPress.DB.DirectDatabaseQuery
			$wpdb->delete( // phpcs:ignore WordPress.DB.DirectDatabaseQuery
				ShortsSchema::reports(),
				array(
					'target_kind' => 'comment',
					'target_id'   => (int) $comment_id,
				)
			);
		}

		$wpdb->delete( ShortsSchema::comments(), array( 'short_id' => $id ) ); // phpcs:ignore WordPress.DB.DirectDatabaseQuery

		// A sound whose only video is going away goes with it; one that other
		// videos use stays, and simply loses a use.
		$row = $this->find( $id );
		if ( null !== $row && (int) $row['sound_id'] > 0 ) {
			$this->release_sound( (int) $row['sound_id'], $id );
		}

		$wpdb->delete( ShortsSchema::shorts(), array( 'id' => $id ) ); // phpcs:ignore WordPress.DB.DirectDatabaseQuery
	}

	/**
	 * Whether a slug is free.
	 *
	 * @param string $slug Candidate.
	 */
	public function slug_taken( string $slug ): bool {
		global $wpdb;

		$found = $wpdb->get_var(
			$wpdb->prepare( 'SELECT id FROM ' . ShortsSchema::shorts() . ' WHERE slug = %s', $slug ) // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.DirectDatabaseQuery
		);

		return null !== $found;
	}

	/**
	 * A slug nothing else is using, derived from a caption.
	 *
	 * @param string $seed    Caption, or anything else to derive from.
	 * @param int    $user_id Account, so two people's "dans" do not collide.
	 */
	public function unique_slug( string $seed, int $user_id ): string {
		$base = StorageKey::slug( '' === trim( $seed ) ? 'video' : $seed );

		if ( '' === $base || 'anime' === $base ) {
			$base = 'video';
		}

		// Trimmed so the suffix below always has room: a slug column is 191
		// characters and a caption is longer than that more often than not.
		$base = substr( $base, 0, 120 );

		$candidate = $base . '-' . $user_id;
		$suffix    = 1;

		while ( $this->slug_taken( $candidate ) ) {
			$candidate = $base . '-' . $user_id . '-' . $suffix;
			++$suffix;
		}

		return $candidate;
	}

	/**
	 * A video by its share slug, if the viewer may open it.
	 *
	 * The slug is what the ghost link carries, so `/tok/<slug>` resolves to
	 * the same row `/shorts/<id>` would, and the same privacy rules apply.
	 *
	 * @param string $slug   Share slug.
	 * @param int    $viewer Viewer.
	 * @return array<string, mixed>|null
	 */
	public function find_by_slug( string $slug, int $viewer = 0 ): ?array {
		global $wpdb;

		$slug = trim( $slug );
		if ( '' === $slug ) {
			return null;
		}

		$row = $wpdb->get_row(
			$wpdb->prepare( // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.DirectDatabaseQuery
				'SELECT * FROM ' . ShortsSchema::shorts() . ' WHERE slug = %s LIMIT 1',
				$slug
			),
			ARRAY_A
		);

		if ( ! is_array( $row ) ) {
			return null;
		}

		return $this->visible_to( $row, $viewer ) ? $row : null;
	}

	/* ── Feeds and listings ──────────────────────────────────────────── */

	/**
	 * The For You feed.
	 *
	 * Not a recommendation engine, and not pretending to be one. Newest first,
	 * with anything the viewer has already been shown pushed behind everything
	 * they have not, and likes breaking the tie inside each group. On a
	 * catalogue this size that is a better feed than any score would be, and
	 * it has the property that matters: swiping never hands back the video you
	 * just swiped past.
	 *
	 * @param int $user_id  Viewer, or 0 when signed out.
	 * @param int $limit    How many.
	 * @param int $offset   How many to skip.
	 * @return array<int, array<string, mixed>>
	 */
	public function for_you( int $user_id, int $limit = 10, int $offset = 0 ): array {
		global $wpdb;

		$shorts = ShortsSchema::shorts();
		$views  = ShortsSchema::views();
		$limit  = $this->page_size( $limit );
		$offset = max( 0, $offset );

		// The Phase C ranker (tag affinity, recency, not-interested) gets first
		// say for a signed-in viewer. It returns null when it has no
		// candidates, and then the plain freshness rule below is the right
		// fallback. Signed out there is no affinity to rank by, and its page
		// cache would also serve a stale page to a brand-new visitor.
		if ( $user_id > 0 ) {
			$ranked = ( new ShortsFeedRanker( $this ) )->page( $user_id, $offset, $limit );

			if ( null !== $ranked ) {
				return $ranked;
			}
		}

		$fresh = gmdate( 'Y-m-d H:i:s', time() - self::FRESH_SECONDS );
		$score = self::SCORE;

		if ( $user_id <= 0 ) {
			$rows = $wpdb->get_results(
				$wpdb->prepare( // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.PreparedSQL.InterpolatedNotPrepared, WordPress.DB.DirectDatabaseQuery
					"SELECT * FROM {$shorts} s
					 WHERE s.published = 1 AND {$this->visible_sql( $user_id, 's' )}
					 ORDER BY ( CASE WHEN s.created_at >= %s THEN 1 ELSE 0 END ) DESC,
					          ( {$score} ) DESC,
					          s.created_at DESC,
					          s.id DESC
					 LIMIT %d OFFSET %d",
					$fresh,
					$limit,
					$offset
				),
				ARRAY_A
			);

			return is_array( $rows ) ? $rows : array();
		}

		$rows = $wpdb->get_results(
			$wpdb->prepare( // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.PreparedSQL.InterpolatedNotPrepared, WordPress.DB.DirectDatabaseQuery
				"SELECT s.*, ( v.id IS NOT NULL ) AS seen
				 FROM {$shorts} s
				 LEFT JOIN {$views} v ON v.short_id = s.id AND v.user_id = %d
				 WHERE s.published = 1 AND {$this->visible_sql( $user_id, 's' )}
				 ORDER BY seen ASC,
				          ( CASE WHEN s.created_at >= %s THEN 1 ELSE 0 END ) DESC,
				          ( {$score} ) DESC,
				          s.created_at DESC,
				          s.id DESC
				 LIMIT %d OFFSET %d",
				$user_id,
				$fresh,
				$limit,
				$offset
			),
			ARRAY_A
		);

		return is_array( $rows ) ? $rows : array();
	}

	/**
	 * The discovery page: what is good that the viewer has not been shown by
	 * the follow graph. Ranked by the same score as For You, but not filtered
	 * to freshness, so it works as a browse surface.
	 *
	 * @param int $limit  How many.
	 * @param int $offset How many to skip.
	 * @param int $viewer Viewer.
	 * @return array<int, array<string, mixed>>
	 */
	public function explore( int $limit = 20, int $offset = 0, int $viewer = 0 ): array {
		global $wpdb;

		$shorts = ShortsSchema::shorts();

		$rows = $wpdb->get_results(
			$wpdb->prepare( // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.PreparedSQL.InterpolatedNotPrepared, WordPress.DB.DirectDatabaseQuery
				"SELECT s.* FROM {$shorts} s
				 WHERE s.published = 1 AND {$this->visible_sql( $viewer, 's' )}
				 ORDER BY s.rank_score DESC, s.like_count DESC, s.created_at DESC, s.id DESC
				 LIMIT %d OFFSET %d",
				$this->page_size( $limit ),
				max( 0, $offset )
			),
			ARRAY_A
		);

		return is_array( $rows ) ? $rows : array();
	}

	/**
	 * Videos by the people a viewer follows.
	 *
	 * @param int $user_id Viewer.
	 * @param int $limit   How many.
	 * @param int $offset  How many to skip.
	 * @return array<int, array<string, mixed>>
	 */
	public function following_feed( int $user_id, int $limit = 10, int $offset = 0 ): array {
		global $wpdb;

		if ( $user_id <= 0 ) {
			return array();
		}

		$shorts  = ShortsSchema::shorts();
		$follows = ShortsSchema::follows();
		$limit   = $this->page_size( $limit );

		$rows = $wpdb->get_results(
			$wpdb->prepare( // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.PreparedSQL.InterpolatedNotPrepared, WordPress.DB.DirectDatabaseQuery
				"SELECT s.* FROM {$shorts} s
				 INNER JOIN {$follows} f ON f.target_id = s.user_id AND f.follower_id = %d
				 WHERE s.published = 1 AND {$this->visible_sql( $user_id, 's' )}
				 ORDER BY s.created_at DESC, s.id DESC
				 LIMIT %d OFFSET %d",
				$user_id,
				$limit,
				max( 0, $offset )
			),
			ARRAY_A
		);

		return is_array( $rows ) ? $rows : array();
	}

	/**
	 * Videos from people who follow back — a friend, not a one-way follow.
	 *
	 * The two EXISTS clauses are the whole point: a row only lands here when
	 * both directions exist, which is what `are_friends()` means elsewhere.
	 *
	 * @param int $user_id Account.
	 * @param int $limit   How many.
	 * @param int $offset  How many to skip.
	 * @return array<int, array<string, mixed>>
	 */
	public function friends_feed( int $user_id, int $limit = 10, int $offset = 0 ): array {
		global $wpdb;

		if ( $user_id <= 0 ) {
			return array();
		}

		$shorts  = ShortsSchema::shorts();
		$follows = ShortsSchema::follows();
		$limit   = $this->page_size( $limit );

		$rows = $wpdb->get_results(
			$wpdb->prepare( // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.PreparedSQL.InterpolatedNotPrepared, WordPress.DB.DirectDatabaseQuery
				"SELECT s.* FROM {$shorts} s
				 WHERE s.published = 1 AND {$this->visible_sql( $user_id, 's' )}
				   AND EXISTS ( SELECT 1 FROM {$follows} a WHERE a.follower_id = %d AND a.target_id = s.user_id )
				   AND EXISTS ( SELECT 1 FROM {$follows} b WHERE b.follower_id = s.user_id AND b.target_id = %d )
				 ORDER BY s.created_at DESC, s.id DESC
				 LIMIT %d OFFSET %d",
				$user_id,
				$user_id,
				$limit,
				max( 0, $offset )
			),
			ARRAY_A
		);

		return is_array( $rows ) ? $rows : array();
	}

	/**
	 * One creator's videos, newest first.
	 *
	 * @param int  $user_id      Creator.
	 * @param int  $limit        How many.
	 * @param int  $offset       How many to skip.
	 * @param bool $include_hidden Whether unpublished rows are included.
	 * @return array<int, array<string, mixed>>
	 */
	public function by_user( int $user_id, int $limit = 20, int $offset = 0, bool $include_hidden = false, int $viewer = 0 ): array {
		global $wpdb;

		$shorts = ShortsSchema::shorts();
		$where  = $include_hidden
			? 's.user_id = %d'
			: 's.user_id = %d AND s.published = 1 AND ' . $this->visible_sql( $viewer, 's' );

		$rows = $wpdb->get_results(
			$wpdb->prepare( // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.PreparedSQL.InterpolatedNotPrepared, WordPress.DB.DirectDatabaseQuery
				"SELECT s.* FROM {$shorts} s WHERE {$where} ORDER BY s.created_at DESC, s.id DESC LIMIT %d OFFSET %d",
				$user_id,
				$this->page_size( $limit ),
				max( 0, $offset )
			),
			ARRAY_A
		);

		return is_array( $rows ) ? $rows : array();
	}

	/**
	 * Videos carrying one tag, most liked first.
	 *
	 * @param string $tag    Tag as written or as folded; both work.
	 * @param int    $limit  How many.
	 * @param int    $offset How many to skip.
	 * @return array<int, array<string, mixed>>
	 */
	public function by_tag( string $tag, int $limit = 20, int $offset = 0, int $viewer = 0 ): array {
		global $wpdb;

		$key = Hashtag::key( $tag );
		if ( '' === $key ) {
			return array();
		}

		$shorts = ShortsSchema::shorts();
		$tags   = ShortsSchema::tags();

		$rows = $wpdb->get_results(
			$wpdb->prepare( // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.PreparedSQL.InterpolatedNotPrepared, WordPress.DB.DirectDatabaseQuery
				"SELECT s.* FROM {$shorts} s
				 INNER JOIN {$tags} t ON t.short_id = s.id
				 WHERE t.tag_key = %s AND s.published = 1 AND {$this->visible_sql( $viewer, 's' )}
				 ORDER BY s.like_count DESC, s.created_at DESC, s.id DESC
				 LIMIT %d OFFSET %d",
				$key,
				$this->page_size( $limit ),
				max( 0, $offset )
			),
			ARRAY_A
		);

		return is_array( $rows ) ? $rows : array();
	}

	/**
	 * How many videos carry a tag, and how it is most often written.
	 *
	 * @param string $tag Tag.
	 * @return array{tag: string, key: string, count: int}
	 */
	public function tag_summary( string $tag, int $viewer = 0 ): array {
		global $wpdb;

		$key = Hashtag::key( $tag );
		if ( '' === $key ) {
			return array(
				'tag'   => $tag,
				'key'   => '',
				'count' => 0,
			);
		}

		$shorts = ShortsSchema::shorts();
		$tags   = ShortsSchema::tags();

		$count = (int) $wpdb->get_var(
			$wpdb->prepare( // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.PreparedSQL.InterpolatedNotPrepared, WordPress.DB.DirectDatabaseQuery
				"SELECT COUNT(*) FROM {$tags} t
				 INNER JOIN {$shorts} s ON s.id = t.short_id AND s.published = 1
				 WHERE t.tag_key = %s AND {$this->visible_sql( $viewer, 's' )}",
				$key
			)
		);

		// Whatever spelling most people used, so the page is titled the way
		// they would write it rather than the way it is indexed.
		$written = (string) $wpdb->get_var(
			$wpdb->prepare( // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.PreparedSQL.InterpolatedNotPrepared, WordPress.DB.DirectDatabaseQuery
				"SELECT t.tag FROM {$tags} t
				 INNER JOIN {$shorts} s ON s.id = t.short_id AND s.published = 1
				 WHERE t.tag_key = %s AND {$this->visible_sql( $viewer, 's' )}
				 GROUP BY t.tag ORDER BY COUNT(*) DESC LIMIT 1",
				$key
			)
		);

		return array(
			'tag'   => '' !== $written ? $written : $tag,
			'key'   => $key,
			'count' => $count,
		);
	}

	/**
	 * The most used tags, for a discover page.
	 *
	 * @param int $limit How many.
	 * @return array<int, array{tag: string, key: string, count: int}>
	 */
	public function trending_tags( int $limit = 20, int $viewer = 0 ): array {
		global $wpdb;

		$shorts = ShortsSchema::shorts();
		$tags   = ShortsSchema::tags();

		$rows = $wpdb->get_results(
			$wpdb->prepare( // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.PreparedSQL.InterpolatedNotPrepared, WordPress.DB.DirectDatabaseQuery
				"SELECT t.tag_key, MAX(t.tag) AS tag, COUNT(*) AS uses
				 FROM {$tags} t
				 INNER JOIN {$shorts} s ON s.id = t.short_id AND s.published = 1
				 WHERE {$this->visible_sql( $viewer, 's' )}
				 GROUP BY t.tag_key
				 ORDER BY uses DESC, t.tag_key ASC
				 LIMIT %d",
				$this->page_size( $limit )
			),
			ARRAY_A
		);

		$out = array();
		foreach ( is_array( $rows ) ? $rows : array() as $row ) {
			$out[] = array(
				'tag'   => (string) $row['tag'],
				'key'   => (string) $row['tag_key'],
				'count' => (int) $row['uses'],
			);
		}

		return $out;
	}

	/**
	 * The tags on one video, as written.
	 *
	 * @param int $short_id Short id.
	 * @return array<int, string>
	 */
	public function tags_of( int $short_id ): array {
		global $wpdb;

		$rows = $wpdb->get_col(
			$wpdb->prepare( 'SELECT tag FROM ' . ShortsSchema::tags() . ' WHERE short_id = %d ORDER BY id ASC', $short_id ) // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.DirectDatabaseQuery
		);

		return array_map( 'strval', (array) $rows );
	}

	/* ── Batched reads for one page ──────────────────────────────────── */

	/**
	 * The tags on several videos at once.
	 *
	 * One query for the page instead of one per video. A feed page is ten
	 * videos and this was ten round trips inside a loop — the shape that makes
	 * a page take a second before the first byte of video is even asked for.
	 *
	 * @param array<int, int> $short_ids Ids on the page.
	 * @return array<int, array<int, string>> Tags, by short id.
	 */
	public function tags_for( array $short_ids ): array {
		global $wpdb;

		$ids = $this->id_list( $short_ids );
		if ( '' === $ids ) {
			return array();
		}

		$rows = $wpdb->get_results(
			// Every value is an int by id_list(), so the list is safe to place
			// directly; prepare() cannot hold a variable-length list.
			'SELECT short_id, tag FROM ' . ShortsSchema::tags() . " WHERE short_id IN ({$ids}) ORDER BY id ASC", // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.PreparedSQL.InterpolatedNotPrepared, WordPress.DB.DirectDatabaseQuery
			ARRAY_A
		);

		$out = array();
		foreach ( is_array( $rows ) ? $rows : array() as $row ) {
			$out[ (int) $row['short_id'] ][] = (string) $row['tag'];
		}

		return $out;
	}

	/**
	 * Several sounds at once.
	 *
	 * @param array<int, int> $sound_ids Sound ids.
	 * @return array<int, array<string, mixed>> Rows, by id.
	 */
	public function sounds_for( array $sound_ids ): array {
		global $wpdb;

		$ids = $this->id_list( $sound_ids );
		if ( '' === $ids ) {
			return array();
		}

		$rows = $wpdb->get_results(
			'SELECT * FROM ' . ShortsSchema::sounds() . " WHERE id IN ({$ids})", // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.PreparedSQL.InterpolatedNotPrepared, WordPress.DB.DirectDatabaseQuery
			ARRAY_A
		);

		$out = array();
		foreach ( is_array( $rows ) ? $rows : array() as $row ) {
			$out[ (int) $row['id'] ] = $row;
		}

		return $out;
	}

	/**
	 * Several videos at once, by id.
	 *
	 * Used to resolve the videos a page's sounds are played from without one
	 * lookup per sound.
	 *
	 * @param array<int, int> $short_ids Ids.
	 * @return array<int, array<string, mixed>> Rows, by id.
	 */
	public function find_many( array $short_ids, int $viewer = 0 ): array {
		global $wpdb;

		$ids = $this->id_list( $short_ids );
		if ( '' === $ids ) {
			return array();
		}

		$rows = $wpdb->get_results(
			'SELECT * FROM ' . ShortsSchema::shorts() . " WHERE id IN ({$ids})", // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.PreparedSQL.InterpolatedNotPrepared, WordPress.DB.DirectDatabaseQuery
			ARRAY_A
		);

		$out = array();
		foreach ( is_array( $rows ) ? $rows : array() as $row ) {
			// Filtered here rather than in SQL: the caller already has the rows
			// in hand and this path is used for sounds and stitch parents, where
			// the id list is short.
			if ( $this->visible_to( $row, $viewer ) ) {
				$out[ (int) $row['id'] ] = $row;
			}
		}

		return $out;
	}

	/**
	 * Which of these creators the viewer follows.
	 *
	 * @param array<int, int> $creator_ids Creators on the page.
	 * @param int             $user_id     Viewer.
	 * @return array<int, bool>
	 */
	public function following_among( array $creator_ids, int $user_id ): array {
		global $wpdb;

		if ( $user_id <= 0 ) {
			return array();
		}

		$ids = $this->id_list( $creator_ids );
		if ( '' === $ids ) {
			return array();
		}

		$rows = $wpdb->get_col(
			$wpdb->prepare( // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.PreparedSQL.InterpolatedNotPrepared, WordPress.DB.DirectDatabaseQuery
				'SELECT target_id FROM ' . ShortsSchema::follows() . " WHERE follower_id = %d AND target_id IN ({$ids})",
				$user_id
			)
		);

		$out = array();
		foreach ( (array) $rows as $value ) {
			$out[ (int) $value ] = true;
		}

		return $out;
	}

	/**
	 * A comma-separated list of unique, positive ids, or '' when there are none.
	 *
	 * Every value is cast, so what comes back is safe to place into SQL
	 * directly — which is necessary, because prepare() has no placeholder for
	 * a list of unknown length.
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

	/* ── Likes, saves and views ──────────────────────────────────────── */

	/**
	 * Like a video, or do nothing if it is already liked.
	 *
	 * @param int $short_id Short id.
	 * @param int $user_id  Viewer.
	 * @return bool Whether this call was the one that liked it.
	 */
	public function like( int $short_id, int $user_id ): bool {
		return $this->set_flag( ShortsSchema::likes(), 'short_id', $short_id, $user_id, 'like_count', 1 );
	}

	/**
	 * Remove a like.
	 *
	 * @param int $short_id Short id.
	 * @param int $user_id  Viewer.
	 * @return bool Whether a like was actually removed.
	 */
	public function unlike( int $short_id, int $user_id ): bool {
		return $this->clear_flag( ShortsSchema::likes(), 'short_id', $short_id, $user_id, 'like_count', 1 );
	}

	/**
	 * Save a video to the viewer's own shelf.
	 *
	 * @param int $short_id Short id.
	 * @param int $user_id  Viewer.
	 */
	public function save( int $short_id, int $user_id ): bool {
		return $this->set_flag( ShortsSchema::saves(), 'short_id', $short_id, $user_id, 'save_count', 1 );
	}

	/**
	 * Take it off again.
	 *
	 * @param int $short_id Short id.
	 * @param int $user_id  Viewer.
	 */
	public function unsave( int $short_id, int $user_id ): bool {
		return $this->clear_flag( ShortsSchema::saves(), 'short_id', $short_id, $user_id, 'save_count', 1 );
	}

	/**
	 * A viewer's saved videos.
	 *
	 * @param int $user_id Viewer.
	 * @param int $limit   How many.
	 * @param int $offset  How many to skip.
	 * @return array<int, array<string, mixed>>
	 */
	public function saved_by( int $user_id, int $limit = 20, int $offset = 0 ): array {
		global $wpdb;

		$shorts = ShortsSchema::shorts();
		$saves  = ShortsSchema::saves();

		$rows = $wpdb->get_results(
			$wpdb->prepare( // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.PreparedSQL.InterpolatedNotPrepared, WordPress.DB.DirectDatabaseQuery
				"SELECT s.* FROM {$shorts} s
				 INNER JOIN {$saves} k ON k.short_id = s.id AND k.user_id = %d
				 WHERE s.published = 1 AND {$this->visible_sql( $user_id, 's' )}
				 ORDER BY k.created_at DESC, s.id DESC
				 LIMIT %d OFFSET %d",
				$user_id,
				$this->page_size( $limit ),
				max( 0, $offset )
			),
			ARRAY_A
		);

		return is_array( $rows ) ? $rows : array();
	}

	/**
	 * Count a view, once per person per video.
	 *
	 * Once, because the number under a video is meant to say how many people
	 * watched it and not how many times a thumb happened to rest on it. The
	 * unique key does the work; a repeat insert fails and changes nothing.
	 *
	 * @param int $short_id Short id.
	 * @param int $user_id  Viewer, or 0 when signed out.
	 */
	public function record_view( int $short_id, int $user_id ): void {
		global $wpdb;

		if ( $user_id <= 0 ) {
			// Nobody to deduplicate against: count it and move on.
			$this->bump( $short_id, 'view_count', 1 );
			return;
		}

		$inserted = $wpdb->insert( // phpcs:ignore WordPress.DB.DirectDatabaseQuery
			ShortsSchema::views(),
			array(
				'short_id'   => $short_id,
				'user_id'    => $user_id,
				'created_at' => current_time( 'mysql', true ),
			)
		);

		if ( false !== $inserted ) {
			$this->bump( $short_id, 'view_count', 1 );
		}
	}

	/**
	 * Drop "seen" rows old enough to be forgotten.
	 *
	 * @return int Rows removed.
	 */
	public function prune_views(): int {
		global $wpdb;

		$cutoff = gmdate( 'Y-m-d H:i:s', time() - ( self::SEEN_DAYS * DAY_IN_SECONDS ) );

		return (int) $wpdb->query(
			$wpdb->prepare( 'DELETE FROM ' . ShortsSchema::views() . ' WHERE created_at < %s', $cutoff ) // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.DirectDatabaseQuery
		);
	}

	/**
	 * Which of these videos the viewer has liked and saved.
	 *
	 * One query per relation for the whole page rather than one per video: the
	 * feed asks this about twenty rows at a time.
	 *
	 * @param array<int, int> $short_ids Ids on the page.
	 * @param int             $user_id   Viewer.
	 * @return array{liked: array<int, bool>, saved: array<int, bool>}
	 */
	public function relations( array $short_ids, int $user_id ): array {
		$empty = array(
			'liked' => array(),
			'saved' => array(),
		);

		if ( $user_id <= 0 || array() === $short_ids ) {
			return $empty;
		}

		return array(
			'liked' => $this->flagged( ShortsSchema::likes(), 'short_id', $short_ids, $user_id ),
			'saved' => $this->flagged( ShortsSchema::saves(), 'short_id', $short_ids, $user_id ),
		);
	}

	/* ── Comments ────────────────────────────────────────────────────── */

	/**
	 * Add a comment, or a reply to one.
	 *
	 * @param int    $short_id  Short id.
	 * @param int    $user_id   Author.
	 * @param string $body      Text.
	 * @param int    $parent_id Comment being replied to, or 0.
	 * @return int|WP_Error New comment id.
	 */
	public function add_comment( int $short_id, int $user_id, string $body, int $parent_id = 0 ) {
		global $wpdb;

		// A reply to a reply is filed under the same parent. One level is what
		// the screen can draw and what a reader can follow.
		if ( $parent_id > 0 ) {
			$parent = $this->comment( $parent_id );

			if ( null === $parent || (int) $parent['short_id'] !== $short_id ) {
				return new WP_Error(
					'animeh_comment_parent_missing',
					__( 'Yanıtlanan yorum bulunamadı.', 'animeh' ),
					array( 'status' => 404 )
				);
			}

			if ( (int) $parent['parent_id'] > 0 ) {
				$parent_id = (int) $parent['parent_id'];
			}
		}

		$inserted = $wpdb->insert( // phpcs:ignore WordPress.DB.DirectDatabaseQuery
			ShortsSchema::comments(),
			array(
				'short_id'   => $short_id,
				'user_id'    => $user_id,
				'parent_id'  => $parent_id,
				'body'       => $body,
				'created_at' => current_time( 'mysql', true ),
			)
		);

		if ( false === $inserted ) {
			return new WP_Error(
				'animeh_comment_insert_failed',
				__( 'Yorum kaydedilemedi.', 'animeh' ),
				array( 'status' => 500 )
			);
		}

		$this->bump( $short_id, 'comment_count', 1 );

		if ( $parent_id > 0 ) {
			$this->bump_comment( $parent_id, 'reply_count', 1 );
		}

		return (int) $wpdb->insert_id;
	}

	/**
	 * One comment.
	 *
	 * @param int $id Comment id.
	 * @return array<string, mixed>|null
	 */
	public function comment( int $id ): ?array {
		global $wpdb;

		$row = $wpdb->get_row(
			$wpdb->prepare( 'SELECT * FROM ' . ShortsSchema::comments() . ' WHERE id = %d', $id ), // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.DirectDatabaseQuery
			ARRAY_A
		);

		return is_array( $row ) ? $row : null;
	}

	/**
	 * Top-level comments on a video, or the replies under one.
	 *
	 * @param int $short_id  Short id.
	 * @param int $parent_id 0 for the top level, or a comment id for replies.
	 * @param int $limit     How many.
	 * @param int $offset    How many to skip.
	 * @return array<int, array<string, mixed>>
	 */
	public function comments( int $short_id, int $parent_id = 0, int $limit = 20, int $offset = 0, string $sort = 'top' ): array {
		global $wpdb;

		$table = ShortsSchema::comments();

		// Replies keep the oldest-first order a thread is read in. The top
		// level has two honest orders: `top` (the ones people liked) and
		// `new` (what just landed). `top` breaks ties by recency so a fresh
		// comment with no likes yet is not buried at the bottom forever.
		if ( $parent_id > 0 ) {
			$order = 'ORDER BY created_at ASC, id ASC';
		} elseif ( 'new' === $sort ) {
			$order = 'ORDER BY created_at DESC, id DESC';
		} else {
			// The pinned comment is the creator's answer, so it leads. The
			// score is signed on purpose: `like_count - dislike_count` on two
			// unsigned columns wraps around and would put a disliked comment
			// at the top of the list.
			$order = 'ORDER BY pinned DESC, ( CAST( like_count AS SIGNED ) - CAST( dislike_count AS SIGNED ) ) DESC, like_count DESC, created_at DESC, id DESC';
		}

		$rows = $wpdb->get_results(
			$wpdb->prepare( // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.PreparedSQL.InterpolatedNotPrepared, WordPress.DB.DirectDatabaseQuery
				"SELECT * FROM {$table}
				 WHERE short_id = %d AND parent_id = %d
				 {$order}
				 LIMIT %d OFFSET %d",
				$short_id,
				$parent_id,
				$this->page_size( $limit ),
				max( 0, $offset )
			),
			ARRAY_A
		);

		return is_array( $rows ) ? $rows : array();
	}

	/**
	 * Who owns a video, without loading the row or asking about privacy.
	 *
	 * Comments are labelled "creator" after the fact, so the answer has to
	 * come even when the viewer could not open the video itself.
	 *
	 * @param int $short_id Short id.
	 */
	public function short_owner( int $short_id ): int {
		global $wpdb;

		return (int) $wpdb->get_var(
			$wpdb->prepare( // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.DirectDatabaseQuery
				'SELECT user_id FROM ' . ShortsSchema::shorts() . ' WHERE id = %d',
				$short_id
			)
		);
	}

	/**
	 * Remove a comment and its replies.
	 *
	 * @param int $id Comment id.
	 */
	public function delete_comment( int $id ): void {
		global $wpdb;

		$comment = $this->comment( $id );
		if ( null === $comment ) {
			return;
		}

		$replies = $wpdb->get_col(
			$wpdb->prepare( 'SELECT id FROM ' . ShortsSchema::comments() . ' WHERE parent_id = %d', $id ) // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.DirectDatabaseQuery
		);

		$ids = array_map( 'intval', (array) $replies );
		$ids[] = $id;

		foreach ( $ids as $comment_id ) {
			$wpdb->delete( ShortsSchema::comment_dislikes(), array( 'comment_id' => $comment_id ) ); // phpcs:ignore WordPress.DB.DirectDatabaseQuery
			$wpdb->delete( ShortsSchema::comment_likes(), array( 'comment_id' => $comment_id ) ); // phpcs:ignore WordPress.DB.DirectDatabaseQuery
			$wpdb->delete( ShortsSchema::comments(), array( 'id' => $comment_id ) ); // phpcs:ignore WordPress.DB.DirectDatabaseQuery
		}

		// The video's counter loses the comment and every reply under it.
		$this->bump( (int) $comment['short_id'], 'comment_count', -count( $ids ) );

		if ( (int) $comment['parent_id'] > 0 ) {
			$this->bump_comment( (int) $comment['parent_id'], 'reply_count', -1 );
		}
	}

	/**
	 * Like a comment.
	 *
	 * @param int $comment_id Comment id.
	 * @param int $user_id    Viewer.
	 */
	public function like_comment( int $comment_id, int $user_id ): bool {
		global $wpdb;

		$inserted = $wpdb->insert( // phpcs:ignore WordPress.DB.DirectDatabaseQuery
			ShortsSchema::comment_likes(),
			array(
				'comment_id' => $comment_id,
				'user_id'    => $user_id,
				'created_at' => current_time( 'mysql', true ),
			)
		);

		if ( false === $inserted ) {
			return false;
		}

		$this->bump_comment( $comment_id, 'like_count', 1 );

		return true;
	}

	/**
	 * Take the like off again.
	 *
	 * @param int $comment_id Comment id.
	 * @param int $user_id    Viewer.
	 */
	public function unlike_comment( int $comment_id, int $user_id ): bool {
		global $wpdb;

		$removed = $wpdb->delete( // phpcs:ignore WordPress.DB.DirectDatabaseQuery
			ShortsSchema::comment_likes(),
			array(
				'comment_id' => $comment_id,
				'user_id'    => $user_id,
			)
		);

		if ( ! $removed ) {
			return false;
		}

		$this->bump_comment( $comment_id, 'like_count', -1 );

		return true;
	}

	/**
	 * Which of these comments the viewer has liked.
	 *
	 * @param array<int, int> $comment_ids Ids on the page.
	 * @param int             $user_id     Viewer.
	 * @return array<int, bool>
	 */
	public function liked_comments( array $comment_ids, int $user_id ): array {
		if ( $user_id <= 0 || array() === $comment_ids ) {
			return array();
		}

		return $this->flagged( ShortsSchema::comment_likes(), 'comment_id', $comment_ids, $user_id );
	}

	/**
	 * Take a dislike off a comment, or put it back.
	 *
	 * The count is kept on the row and shown nowhere: the app subtracts it
	 * from the top sort and never renders it, because an open dislike count
	 * is a downvote pile the comment's author did not ask to stand under.
	 *
	 * @param int  $comment_id Comment id.
	 * @param int  $user_id    Viewer.
	 * @param bool $on         True to dislike, false to undo.
	 */
	public function dislike_comment( int $comment_id, int $user_id, bool $on = true ): bool {
		global $wpdb;

		$attempted = true === $on
			? $wpdb->insert( // phpcs:ignore WordPress.DB.DirectDatabaseQuery
				ShortsSchema::comment_dislikes(),
				array(
					'comment_id' => $comment_id,
					'user_id'    => $user_id,
					'created_at' => current_time( 'mysql', true ),
				)
			)
			: $wpdb->delete( // phpcs:ignore WordPress.DB.DirectDatabaseQuery
				ShortsSchema::comment_dislikes(),
				array(
					'comment_id' => $comment_id,
					'user_id'    => $user_id,
				)
			);

		if ( false === $attempted || 0 === (int) $attempted ) {
			return false;
		}

		$this->bump_comment( $comment_id, 'dislike_count', true === $on ? 1 : -1 );

		return true;
	}

	/**
	 * Which of these comments the viewer has disliked.
	 *
	 * @param array<int, int> $comment_ids Ids on the page.
	 * @param int             $user_id     Viewer.
	 * @return array<int, bool>
	 */
	public function disliked_comments( array $comment_ids, int $user_id ): array {
		if ( $user_id <= 0 || array() === $comment_ids ) {
			return array();
		}

		return $this->flagged( ShortsSchema::comment_dislikes(), 'comment_id', $comment_ids, $user_id );
	}

	/**
	 * Mark (or unmark) a comment as one the video's creator liked.
	 *
	 * Purely a badge for the app: it says "the creator answered this", which
	 * is the single most useful signal in a comment list.
	 *
	 * @param int  $comment_id Comment id.
	 * @param bool $on         Liked or not.
	 */
	public function mark_creator_like( int $comment_id, bool $on ): void {
		global $wpdb;

		$wpdb->update( // phpcs:ignore WordPress.DB.DirectDatabaseQuery
			ShortsSchema::comments(),
			array( 'creator_liked' => $on ? 1 : 0 ),
			array( 'id' => $comment_id ),
			array( '%d' ),
			array( '%d' )
		);
	}

	/**
	 * Pin one comment, which unpins whatever the video had pinned.
	 *
	 * One per video: the pinned slot is the creator's single announcement,
	 * and a second one would make the list's order a lie.
	 *
	 * @param int $comment_id Comment id.
	 * @param int $short_id   Its video.
	 */
	public function pin_comment( int $comment_id, int $short_id ): bool {
		global $wpdb;

		$table = ShortsSchema::comments();

		$wpdb->query( // phpcs:ignore WordPress.DB.DirectDatabaseQuery, WordPress.DB.PreparedSQL.InterpolatedNotPrepared
			$wpdb->prepare( "UPDATE {$table} SET pinned = 0 WHERE short_id = %d", $short_id )
		);

		return false !== $wpdb->update( // phpcs:ignore WordPress.DB.DirectDatabaseQuery
			$table,
			array( 'pinned' => 1 ),
			array( 'id' => $comment_id ),
			array( '%d' ),
			array( '%d' )
		);
	}

	/**
	 * Unpin a comment.
	 *
	 * @param int $comment_id Comment id.
	 */
	public function unpin_comment( int $comment_id ): bool {
		global $wpdb;

		return false !== $wpdb->update( // phpcs:ignore WordPress.DB.DirectDatabaseQuery
			ShortsSchema::comments(),
			array( 'pinned' => 0 ),
			array( 'id' => $comment_id ),
			array( '%d' ),
			array( '%d' )
		);
	}

	/**
	 * Resolve the `@handles` in a body and store who was mentioned.
	 *
	 * Rewritten rather than appended: editing a comment removes the mention
	 * that was taken out. A handle nobody holds, the author themselves, and
	 * any pair with a block between them are dropped silently — mentioning
	 * someone must not be a way around a block.
	 *
	 * @param int    $short_id   The video it belongs to.
	 * @param int    $comment_id Comment id, or 0 for a video description.
	 * @param int    $actor_id   Who wrote it.
	 * @param string $text       Body as typed.
	 * @return array<int, int> User ids the app should notify.
	 */
	public function sync_mentions( int $short_id, int $comment_id, int $actor_id, string $text ): array {
		global $wpdb;

		$table = ShortsSchema::mentions();

		$wpdb->delete( // phpcs:ignore WordPress.DB.DirectDatabaseQuery
			$table,
			$comment_id > 0
				? array( 'comment_id' => $comment_id )
				: array(
					'short_id'   => $short_id,
					'comment_id' => 0,
				)
		);

		$notify = array();

		foreach ( Mention::handles( $text ) as $handle ) {
			$user_id = $this->user_by_login( $handle );

			if ( $user_id <= 0 || $user_id === $actor_id ) {
				continue;
			}

			if ( $actor_id > 0 && $this->blocked_between( $actor_id, $user_id ) ) {
				continue;
			}

			$wpdb->insert( // phpcs:ignore WordPress.DB.DirectDatabaseQuery
				$table,
				array(
					'short_id'   => $short_id,
					'comment_id' => $comment_id,
					'user_id'    => $user_id,
					'created_at' => current_time( 'mysql', true ),
				)
			);

			$notify[] = $user_id;
		}

		return array_values( array_unique( $notify ) );
	}

	/**
	 * The account a folded handle belongs to, or 0.
	 *
	 * @param string $handle Folded login.
	 */
	public function user_by_login( string $handle ): int {
		if ( '' === $handle || ! function_exists( 'get_user_by' ) ) {
			return 0;
		}

		$user = get_user_by( 'login', $handle );

		return $user instanceof \WP_User ? (int) $user->ID : 0;
	}

	/**
	 * Creators to suggest when the friends feed is empty.
	 *
	 * The people the viewer's friends follow and the viewer does not: a
	 * friend's follow is the cheapest honest signal there is, and it fills a
	 * cold feed with somebody the viewer can actually reach. Most friends
	 * agreeing comes first.
	 *
	 * @param int    $user_id Viewer.
	 * @param string $q       Login prefix filter, already folded.
	 * @param int    $limit   Most rows.
	 * @return array<int, int>
	 */
	public function suggest_creators( int $user_id, string $q = '', int $limit = 8 ): array {
		global $wpdb;

		if ( $user_id <= 0 ) {
			return array();
		}

		$follows = ShortsSchema::follows();
		$users   = $wpdb->users;
		$limit   = max( 1, min( 8, $limit ) );

		$where  = '';
		$params = array( $user_id, $user_id, $user_id );

		if ( '' !== trim( $q ) ) {
			$where   .= ' AND u.user_login LIKE %s';
			$params[] = '%' . $wpdb->esc_like( trim( $q ) ) . '%';
		}

		$params[] = $limit;

		$ids = $wpdb->get_col( // phpcs:ignore WordPress.DB.DirectDatabaseQuery, WordPress.DB.PreparedSQL.InterpolatedNotPrepared
			$wpdb->prepare(
				"SELECT f2.target_id
				 FROM {$follows} f1
				 INNER JOIN {$follows} f2 ON f2.follower_id = f1.target_id
				 INNER JOIN {$users} u ON u.ID = f2.target_id
				 WHERE f1.follower_id = %d
				   AND f2.target_id <> %d
				   AND f2.target_id NOT IN ( SELECT target_id FROM {$follows} WHERE follower_id = %d ){$where}
				 GROUP BY f2.target_id
				 ORDER BY COUNT(*) DESC, f2.target_id ASC
				 LIMIT %d",
				...$params
			)
		);

		return array_map( 'intval', is_array( $ids ) ? $ids : array() );
	}

	/**
	 * Cron event that opens scheduled videos when their time comes.
	 */
	public const PUBLISH_HOOK = 'animeh_tok_publish_due';

	/**
	 * Hook the ten-minute pass up.
	 */
	public static function register_publish_cron(): void {
		add_filter( 'cron_schedules', array( self::class, 'cron_schedules' ) );
		add_action( self::PUBLISH_HOOK, array( self::class, 'publish_due' ) );

		if ( function_exists( 'wp_next_scheduled' ) && false === wp_next_scheduled( self::PUBLISH_HOOK ) ) {
			wp_schedule_event( time() + 10 * MINUTE_IN_SECONDS, 'animeh_ten_minutes', self::PUBLISH_HOOK );
		}
	}

	/**
	 * A ten-minute schedule, because WordPress ships only hourly and daily.
	 *
	 * @param array<string, array<string, mixed>> $schedules Schedules.
	 * @return array<string, array<string, mixed>>
	 */
	public static function cron_schedules( $schedules ) {
		if ( ! isset( $schedules['animeh_ten_minutes'] ) ) {
			$schedules['animeh_ten_minutes'] = array(
				'interval' => 10 * MINUTE_IN_SECONDS,
				'display'  => __( 'Animeh: on dakikada bir', 'animeh' ),
			);
		}

		return $schedules;
	}

	/**
	 * Open everything whose time has come and tell its followers.
	 *
	 * The notification only goes on the queue — the drain sends it — and the
	 * schedule is cleared once it is queued, so an hourly cron tick cannot
	 * ring the same phones twice. Visibility never depended on this pass:
	 * visible_sql() already hides a scheduled row until publish_at.
	 *
	 * @return int Videos opened in this pass.
	 */
	public static function publish_due(): int {
		global $wpdb;

		$table = ShortsSchema::shorts();
		$due   = $wpdb->get_results( // phpcs:ignore WordPress.DB.DirectDatabaseQuery, WordPress.DB.PreparedSQL.InterpolatedNotPrepared
			$wpdb->prepare(
				"SELECT id, user_id FROM {$table}
				 WHERE published = 1 AND publish_at IS NOT NULL AND publish_at <= %s
				 ORDER BY publish_at ASC
				 LIMIT 100",
				gmdate( 'Y-m-d H:i:s' )
			)
		);

		$opened = 0;

		foreach ( is_array( $due ) ? $due : array() as $row ) {
			$opened++;

			$followers = $wpdb->get_col( // phpcs:ignore WordPress.DB.DirectDatabaseQuery, WordPress.DB.PreparedSQL.InterpolatedNotPrepared
				$wpdb->prepare(
					'SELECT follower_id FROM ' . ShortsSchema::follows() . ' WHERE target_id = %d',
					(int) $row->user_id
				)
			);

			if ( is_array( $followers ) && array() !== $followers ) {
				$user = get_userdata( (int) $row->user_id );
				$name = $user instanceof \WP_User ? (string) $user->display_name : __( 'Takip ettiğin bir yaratıcı', 'animeh' );

				( new Notifier() )->to_users(
					array_map( 'intval', $followers ),
					__( 'Planlanan video yayında', 'animeh' ),
					sprintf(
						/* translators: %s: display name */
						__( '%s planladığı videoyu yayınladı.', 'animeh' ),
						$name
					),
					array(
						'type'     => 'scheduled_live',
						'short_id' => (string) $row->id,
					)
				);
			}

			$wpdb->update( // phpcs:ignore WordPress.DB.DirectDatabaseQuery
				$table,
				array( 'publish_at' => null ),
				array( 'id' => (int) $row->id )
			);
		}

		return $opened;
	}

	/* ── Sounds ──────────────────────────────────────────────────────── */

	/**
	 * Register the sound a new video brings with it.
	 *
	 * Every video has one whether its creator thought about it or not — it is
	 * that video's own audio — so the sound page has something to list from
	 * the first upload rather than only once somebody reuses one.
	 *
	 * @param string $title    What to call it.
	 * @param string $author   Whose it is.
	 * @param int    $user_id  Creator.
	 * @return int New sound id, or 0 on failure.
	 */
	public function create_sound( string $title, string $author, int $user_id ): int {
		global $wpdb;

		$inserted = $wpdb->insert( // phpcs:ignore WordPress.DB.DirectDatabaseQuery
			ShortsSchema::sounds(),
			array(
				'title'      => $title,
				'author'     => $author,
				'created_by' => $user_id,
				'use_count'  => 0,
				'created_at' => current_time( 'mysql', true ),
			)
		);

		return false === $inserted ? 0 : (int) $wpdb->insert_id;
	}

	/**
	 * Point a sound at the video it is played from, and count a use.
	 *
	 * @param int $sound_id Sound id.
	 * @param int $short_id Video the audio lives in.
	 */
	public function attach_sound( int $sound_id, int $short_id ): void {
		global $wpdb;

		$sound = $this->sound( $sound_id );
		if ( null === $sound ) {
			return;
		}

		$row = array( 'use_count' => (int) $sound['use_count'] + 1 );

		// The first video using a sound is where it is played from. A later
		// one does not move it, or deleting that video would silence the page.
		if ( (int) $sound['origin_short_id'] <= 0 ) {
			$row['origin_short_id'] = $short_id;
		}

		$wpdb->update( ShortsSchema::sounds(), $row, array( 'id' => $sound_id ) ); // phpcs:ignore WordPress.DB.DirectDatabaseQuery
	}

	/**
	 * Rename a sound.
	 *
	 * @param int    $sound_id Sound id.
	 * @param string $title    New title.
	 */
	public function rename_sound( int $sound_id, string $title ): bool {
		global $wpdb;

		return false !== $wpdb->update( ShortsSchema::sounds(), array( 'title' => $title ), array( 'id' => $sound_id ) ); // phpcs:ignore WordPress.DB.DirectDatabaseQuery
	}

	/**
	 * Remember which picture a sound is shown with.
	 *
	 * @param int    $sound_id Sound id.
	 * @param string $key      Storage key of a video cover.
	 */
	public function set_sound_cover( int $sound_id, string $key ): void {
		global $wpdb;

		$wpdb->update( ShortsSchema::sounds(), array( 'cover_key' => $key ), array( 'id' => $sound_id ) ); // phpcs:ignore WordPress.DB.DirectDatabaseQuery
	}

	/**
	 * One sound.
	 *
	 * @param int $id Sound id.
	 * @return array<string, mixed>|null
	 */
	public function sound( int $id ): ?array {
		global $wpdb;

		$row = $wpdb->get_row(
			$wpdb->prepare( 'SELECT * FROM ' . ShortsSchema::sounds() . ' WHERE id = %d', $id ), // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.DirectDatabaseQuery
			ARRAY_A
		);

		return is_array( $row ) ? $row : null;
	}

	/**
	 * Videos using one sound, most liked first.
	 *
	 * @param int $sound_id Sound id.
	 * @param int $limit    How many.
	 * @param int $offset   How many to skip.
	 * @return array<int, array<string, mixed>>
	 */
	public function by_sound( int $sound_id, int $limit = 20, int $offset = 0, int $viewer = 0 ): array {
		global $wpdb;

		$shorts = ShortsSchema::shorts();
		$visible = $this->visible_sql( $viewer, 's' );

		$rows = $wpdb->get_results(
			$wpdb->prepare( // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.PreparedSQL.InterpolatedNotPrepared, WordPress.DB.DirectDatabaseQuery
				"SELECT s.* FROM {$shorts} s
				 WHERE s.sound_id = %d AND s.published = 1 AND {$visible}
				 ORDER BY s.like_count DESC, s.created_at DESC, s.id DESC
				 LIMIT %d OFFSET %d",
				$sound_id,
				$this->page_size( $limit ),
				max( 0, $offset )
			),
			ARRAY_A
		);

		return is_array( $rows ) ? $rows : array();
	}

	/**
	 * Let go of a sound a deleted video was using.
	 *
	 * @param int $sound_id Sound id.
	 * @param int $short_id The video going away.
	 */
	private function release_sound( int $sound_id, int $short_id ): void {
		global $wpdb;

		$sound = $this->sound( $sound_id );
		if ( null === $sound ) {
			return;
		}

		$remaining = (int) $sound['use_count'] - 1;

		if ( $remaining <= 0 ) {
			$wpdb->delete( ShortsSchema::sounds(), array( 'id' => $sound_id ) ); // phpcs:ignore WordPress.DB.DirectDatabaseQuery
			return;
		}

		// The chosen picture may have been this video's cover. Cleared rather
		// than checked: the next sound page picks again, and the brightness of
		// every candidate is remembered, so picking again costs one query.
		$row = array(
			'use_count' => $remaining,
			'cover_key' => '',
		);

		// The page has to be played from something that still exists.
		if ( (int) $sound['origin_short_id'] === $short_id ) {
			$next = (int) $wpdb->get_var(
				$wpdb->prepare( // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.PreparedSQL.InterpolatedNotPrepared, WordPress.DB.DirectDatabaseQuery
					'SELECT id FROM ' . ShortsSchema::shorts() . ' WHERE sound_id = %d AND id <> %d ORDER BY id ASC LIMIT 1',
					$sound_id,
					$short_id
				)
			);

			$row['origin_short_id'] = $next;
		}

		$wpdb->update( ShortsSchema::sounds(), $row, array( 'id' => $sound_id ) ); // phpcs:ignore WordPress.DB.DirectDatabaseQuery
	}

	/* ── Follows ─────────────────────────────────────────────────────── */

	/**
	 * Follow somebody.
	 *
	 * One-directional and unconfirmed, unlike the friendship the rest of the
	 * app uses: following is a statement about what you want to see, not a
	 * request for anything from the person followed.
	 *
	 * @param int $follower_id Who is following.
	 * @param int $target_id   Who is followed.
	 */
	public function follow( int $follower_id, int $target_id ): bool {
		global $wpdb;

		if ( $follower_id <= 0 || $target_id <= 0 || $follower_id === $target_id ) {
			return false;
		}

		$inserted = $wpdb->insert( // phpcs:ignore WordPress.DB.DirectDatabaseQuery
			ShortsSchema::follows(),
			array(
				'follower_id' => $follower_id,
				'target_id'   => $target_id,
				'created_at'  => current_time( 'mysql', true ),
			)
		);

		return false !== $inserted;
	}

	/**
	 * Stop following.
	 *
	 * @param int $follower_id Who is following.
	 * @param int $target_id   Who is followed.
	 */
	public function unfollow( int $follower_id, int $target_id ): bool {
		global $wpdb;

		return (bool) $wpdb->delete( // phpcs:ignore WordPress.DB.DirectDatabaseQuery
			ShortsSchema::follows(),
			array(
				'follower_id' => $follower_id,
				'target_id'   => $target_id,
			)
		);
	}

	/**
	 * Whether one account follows another.
	 *
	 * @param int $follower_id Who might be following.
	 * @param int $target_id   Who might be followed.
	 */
	public function follows( int $follower_id, int $target_id ): bool {
		global $wpdb;

		if ( $follower_id <= 0 || $target_id <= 0 ) {
			return false;
		}

		$found = $wpdb->get_var(
			$wpdb->prepare( // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.PreparedSQL.InterpolatedNotPrepared, WordPress.DB.DirectDatabaseQuery
				'SELECT id FROM ' . ShortsSchema::follows() . ' WHERE follower_id = %d AND target_id = %d',
				$follower_id,
				$target_id
			)
		);

		return null !== $found;
	}

	/**
	 * Point a video into your own feed.
	 *
	 * One row per pair, so tapping twice is one repost; the counter on the
	 * video only moves when the row was actually new.
	 *
	 * @param int $short_id Video.
	 * @param int $user_id  Who reposts.
	 * @return bool True when this call added the repost.
	 */
	public function repost( int $short_id, int $user_id ): bool {
		global $wpdb;

		if ( $short_id <= 0 || $user_id <= 0 ) {
			return false;
		}

		$inserted = $wpdb->insert( // phpcs:ignore WordPress.DB.DirectDatabaseQuery
			ShortsSchema::reposts(),
			array(
				'short_id'   => $short_id,
				'user_id'    => $user_id,
				'created_at' => current_time( 'mysql', true ),
			)
		);

		if ( false === $inserted ) {
			return false;
		}

		$wpdb->query( // phpcs:ignore WordPress.DB.DirectDatabaseQuery, WordPress.DB.PreparedSQL.NotPrepared
			$wpdb->prepare(
				'UPDATE ' . ShortsSchema::shorts() . ' SET repost_count = repost_count + 1 WHERE id = %d',
				$short_id
			)
		);

		return true;
	}

	/**
	 * Take a repost back out of your feed.
	 *
	 * @param int $short_id Video.
	 * @param int $user_id  Who reposted.
	 * @return bool True when a row was removed.
	 */
	public function unrepost( int $short_id, int $user_id ): bool {
		global $wpdb;

		$deleted = $wpdb->delete( // phpcs:ignore WordPress.DB.DirectDatabaseQuery
			ShortsSchema::reposts(),
			array(
				'short_id' => $short_id,
				'user_id'  => $user_id,
			)
		);

		if ( ! $deleted ) {
			return false;
		}

		$wpdb->query( // phpcs:ignore WordPress.DB.DirectDatabaseQuery, WordPress.DB.PreparedSQL.NotPrepared
			$wpdb->prepare(
				'UPDATE ' . ShortsSchema::shorts() . ' SET repost_count = GREATEST(repost_count - 1, 0) WHERE id = %d',
				$short_id
			)
		);

		return true;
	}

	/**
	 * Whether a viewer reposted a video.
	 *
	 * @param int $short_id Video.
	 * @param int $user_id  Viewer.
	 */
	public function has_reposted( int $short_id, int $user_id ): bool {
		global $wpdb;

		if ( $user_id <= 0 ) {
			return false;
		}

		$found = $wpdb->get_var(
			$wpdb->prepare( // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.DirectDatabaseQuery
				'SELECT id FROM ' . ShortsSchema::reposts() . ' WHERE short_id = %d AND user_id = %d',
				$short_id,
				$user_id
			)
		);

		return null !== $found;
	}

	/**
	 * The videos one account reposted, newest first.
	 *
	 * @param int $user_id Whose reposts.
	 * @param int $limit   How many.
	 * @param int $offset  How many to skip.
	 * @param int $viewer  Viewer.
	 * @return array<int, array<string, mixed>>
	 */
	public function reposts_by_user( int $user_id, int $limit = 20, int $offset = 0, int $viewer = 0 ): array {
		global $wpdb;

		$shorts  = ShortsSchema::shorts();
		$reposts = ShortsSchema::reposts();

		$rows = $wpdb->get_results(
			$wpdb->prepare( // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.PreparedSQL.InterpolatedNotPrepared, WordPress.DB.DirectDatabaseQuery
				"SELECT s.*, r.created_at AS reposted_at FROM {$reposts} r
				 INNER JOIN {$shorts} s ON s.id = r.short_id
				 WHERE r.user_id = %d AND s.published = 1 AND {$this->visible_sql( $viewer, 's' )}
				 ORDER BY r.created_at DESC, r.id DESC
				 LIMIT %d OFFSET %d",
				$user_id,
				$this->page_size( $limit ),
				max( 0, $offset )
			),
			ARRAY_A
		);

		return is_array( $rows ) ? $rows : array();
	}

	/**
	 * Hide an account in both directions.
	 *
	 * Blocking also drops the follows between the pair: staying followed to
	 * somebody whose videos no longer appear fills a feed with holes.
	 *
	 * @param int $blocker_id Who blocks.
	 * @param int $blocked_id Who is blocked.
	 */
	public function block( int $blocker_id, int $blocked_id ): bool {
		global $wpdb;

		if ( $blocker_id <= 0 || $blocked_id <= 0 || $blocker_id === $blocked_id ) {
			return false;
		}

		$inserted = $wpdb->insert( // phpcs:ignore WordPress.DB.DirectDatabaseQuery
			ShortsSchema::blocks(),
			array(
				'blocker_id' => $blocker_id,
				'blocked_id' => $blocked_id,
				'created_at' => current_time( 'mysql', true ),
			)
		);

		$this->unfollow( $blocker_id, $blocked_id );
		$this->unfollow( $blocked_id, $blocker_id );

		return false !== $inserted;
	}

	/**
	 * Undo a block.
	 *
	 * @param int $blocker_id Who blocked.
	 * @param int $blocked_id Who was blocked.
	 */
	public function unblock( int $blocker_id, int $blocked_id ): bool {
		global $wpdb;

		return (bool) $wpdb->delete( // phpcs:ignore WordPress.DB.DirectDatabaseQuery
			ShortsSchema::blocks(),
			array(
				'blocker_id' => $blocker_id,
				'blocked_id' => $blocked_id,
			)
		);
	}

	/**
	 * Whether either side blocked the other.
	 *
	 * @param int $a One account.
	 * @param int $b The other.
	 */
	public function blocked_between( int $a, int $b ): bool {
		global $wpdb;

		if ( $a <= 0 || $b <= 0 ) {
			return false;
		}

		$found = $wpdb->get_var(
			$wpdb->prepare( // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.DirectDatabaseQuery
				'SELECT id FROM ' . ShortsSchema::blocks() . '
				 WHERE ( blocker_id = %d AND blocked_id = %d ) OR ( blocker_id = %d AND blocked_id = %d )',
				$a,
				$b,
				$b,
				$a
			)
		);

		return null !== $found;
	}

	/**
	 * The accounts one viewer blocked, newest first.
	 *
	 * @param int $blocker_id Viewer.
	 * @return array<int, array<string, mixed>>
	 */
	public function blocked_users( int $blocker_id ): array {
		global $wpdb;

		if ( $blocker_id <= 0 ) {
			return array();
		}

		$rows = $wpdb->get_results(
			$wpdb->prepare( // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.DirectDatabaseQuery
				'SELECT blocked_id, created_at FROM ' . ShortsSchema::blocks() . '
				 WHERE blocker_id = %d ORDER BY created_at DESC, id DESC',
				$blocker_id
			),
			ARRAY_A
		);

		return is_array( $rows ) ? $rows : array();
	}

	/**
	 * Accounts on one side of the follow graph.
	 *
	 * @param int    $user_id   Account.
	 * @param string $direction 'followers' or 'following'.
	 * @param int    $limit     How many.
	 * @param int    $offset    How many to skip.
	 * @return array<int, int> User ids.
	 */
	public function follow_list( int $user_id, string $direction = 'followers', int $limit = 30, int $offset = 0 ): array {
		global $wpdb;

		$table = ShortsSchema::follows();

		if ( 'following' === $direction ) {
			$where  = 'follower_id = %d';
			$select = 'target_id';
		} else {
			$where  = 'target_id = %d';
			$select = 'follower_id';
		}

		$rows = $wpdb->get_col(
			$wpdb->prepare( // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.PreparedSQL.InterpolatedNotPrepared, WordPress.DB.DirectDatabaseQuery
				"SELECT {$select} FROM {$table} WHERE {$where} ORDER BY created_at DESC LIMIT %d OFFSET %d",
				$user_id,
				$this->page_size( $limit ),
				max( 0, $offset )
			)
		);

		return array_map( 'intval', (array) $rows );
	}

	/* ── Search ──────────────────────────────────────────────────────── */

	/**
	 * Videos whose caption contains a phrase.
	 *
	 * @param string $query  What was typed.
	 * @param int    $limit  How many.
	 * @param int    $offset How many to skip.
	 * @return array<int, array<string, mixed>>
	 */
	public function search( string $query, int $limit = 20, int $offset = 0, int $viewer = 0 ): array {
		global $wpdb;

		$query = trim( $query );
		if ( '' === $query ) {
			return array();
		}

		$shorts = ShortsSchema::shorts();
		$like   = '%' . $wpdb->esc_like( $query ) . '%';

		$rows = $wpdb->get_results(
			$wpdb->prepare( // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.PreparedSQL.InterpolatedNotPrepared, WordPress.DB.DirectDatabaseQuery
				"SELECT s.* FROM {$shorts} s
				 WHERE s.published = 1 AND s.description LIKE %s AND {$this->visible_sql( $viewer, 's' )}
				 ORDER BY s.like_count DESC, s.created_at DESC, s.id DESC
				 LIMIT %d OFFSET %d",
				$like,
				$this->page_size( $limit ),
				max( 0, $offset )
			),
			ARRAY_A
		);

		return is_array( $rows ) ? $rows : array();
	}

	/**
	 * Sounds whose title or author contains a phrase.
	 *
	 * @param string $query What was typed.
	 * @param int    $limit How many.
	 * @return array<int, array<string, mixed>>
	 */
	public function search_sounds( string $query, int $limit = 20 ): array {
		global $wpdb;

		$query = trim( $query );
		if ( '' === $query ) {
			return array();
		}

		$sounds = ShortsSchema::sounds();
		$like   = '%' . $wpdb->esc_like( $query ) . '%';

		$rows = $wpdb->get_results(
			$wpdb->prepare( // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.PreparedSQL.InterpolatedNotPrepared, WordPress.DB.DirectDatabaseQuery
				"SELECT * FROM {$sounds}
				 WHERE title LIKE %s OR author LIKE %s
				 ORDER BY use_count DESC, id DESC
				 LIMIT %d",
				$like,
				$like,
				$this->page_size( $limit )
			),
			ARRAY_A
		);

		return is_array( $rows ) ? $rows : array();
	}

	/**
	 * Tags matching a phrase.
	 *
	 * @param string $query What was typed.
	 * @param int    $limit How many.
	 * @return array<int, array{tag: string, key: string, count: int}>
	 */
	public function search_tags( string $query, int $limit = 20, int $viewer = 0 ): array {
		global $wpdb;

		$key = Hashtag::key( $query );
		if ( '' === $key ) {
			return array();
		}

		$shorts = ShortsSchema::shorts();
		$tags   = ShortsSchema::tags();
		$like   = '%' . $wpdb->esc_like( $key ) . '%';

		$rows = $wpdb->get_results(
			$wpdb->prepare( // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.PreparedSQL.InterpolatedNotPrepared, WordPress.DB.DirectDatabaseQuery
				"SELECT t.tag_key, MAX(t.tag) AS tag, COUNT(*) AS uses
				 FROM {$tags} t
				 INNER JOIN {$shorts} s ON s.id = t.short_id AND s.published = 1
				 WHERE t.tag_key LIKE %s AND {$this->visible_sql( $viewer, 's' )}
				 GROUP BY t.tag_key
				 ORDER BY uses DESC
				 LIMIT %d",
				$like,
				$this->page_size( $limit )
			),
			ARRAY_A
		);

		$out = array();
		foreach ( is_array( $rows ) ? $rows : array() as $row ) {
			$out[] = array(
				'tag'   => (string) $row['tag'],
				'key'   => (string) $row['tag_key'],
				'count' => (int) $row['uses'],
			);
		}

		return $out;
	}

	/* ── What happened while you were away ───────────────────────────── */

	/**
	 * Everything somebody else did to you, newest first.
	 *
	 * Derived rather than stored. A notifications table would need a write on
	 * every follow, like and comment, a second write to undo each one, and
	 * would still drift the first time a path forgot to keep it — and the rows
	 * that answer the question are already here, each with the moment it
	 * happened on it. Three reads and a sort is cheaper than a table nobody
	 * can prove is correct.
	 *
	 * Your own actions are left out: nobody needs telling they liked something.
	 *
	 * @param int    $user_id Whose bell this is.
	 * @param int    $limit   How many.
	 * @param string $kind    all, likes, comments, mentions or followers.
	 * @return array<int, array<string, mixed>>
	 */
	public function notifications( int $user_id, int $limit = 40, string $kind = 'all' ): array {
		global $wpdb;

		if ( $user_id <= 0 ) {
			return array();
		}

		$limit    = $this->page_size( $limit );
		$shorts   = ShortsSchema::shorts();
		$likes    = ShortsSchema::likes();
		$comments = ShortsSchema::comments();
		$follows  = ShortsSchema::follows();
		$reposts  = ShortsSchema::reposts();
		$clikes   = ShortsSchema::comment_likes();
		$mentions = ShortsSchema::mentions();

		// The tab names in the app, not the row types: one tab can gather two
		// row types (a comment and its reply), and the client should not have
		// to know that.
		$groups = array(
			'likes'     => array( 'like', 'comment_like' ),
			'comments'  => array( 'comment', 'comment_reply' ),
			'mentions'  => array( 'mention' ),
			'followers' => array( 'follow' ),
		);

		$wanted = $groups[ $kind ] ?? null;

		/**
		 * Whether a kind survives the current filter.
		 *
		 * @param string $row_kind Kind about to be added.
		 */
		$keep = static function ( string $row_kind ) use ( $wanted ): bool {
			return null === $wanted || in_array( $row_kind, $wanted, true );
		};

		$rows = array();

		$followers = $wpdb->get_results(
			$wpdb->prepare( // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.PreparedSQL.InterpolatedNotPrepared, WordPress.DB.DirectDatabaseQuery
				"SELECT follower_id AS actor_id, created_at, 0 AS short_id, '' AS body
				 FROM {$follows}
				 WHERE target_id = %d AND follower_id <> %d
				 ORDER BY created_at DESC, id DESC
				 LIMIT %d",
				$user_id,
				$user_id,
				$limit
			),
			ARRAY_A
		);

		foreach ( is_array( $followers ) ? $followers : array() as $row ) {
			$row['kind'] = 'follow';
			$rows[]      = $row;
		}

		$liked = $wpdb->get_results(
			$wpdb->prepare( // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.PreparedSQL.InterpolatedNotPrepared, WordPress.DB.DirectDatabaseQuery
				"SELECT l.user_id AS actor_id, l.created_at, l.short_id, '' AS body
				 FROM {$likes} l
				 INNER JOIN {$shorts} s ON s.id = l.short_id
				 WHERE s.user_id = %d AND l.user_id <> %d
				 ORDER BY l.created_at DESC, l.id DESC
				 LIMIT %d",
				$user_id,
				$user_id,
				$limit
			),
			ARRAY_A
		);

		foreach ( is_array( $liked ) ? $liked : array() as $row ) {
			$row['kind'] = 'like';
			$rows[]      = $row;
		}

		$said = $wpdb->get_results(
			$wpdb->prepare( // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.PreparedSQL.InterpolatedNotPrepared, WordPress.DB.DirectDatabaseQuery
				"SELECT c.user_id AS actor_id, c.created_at, c.short_id, c.body
				 FROM {$comments} c
				 INNER JOIN {$shorts} s ON s.id = c.short_id
				 WHERE s.user_id = %d AND c.user_id <> %d
				 ORDER BY c.created_at DESC, c.id DESC
				 LIMIT %d",
				$user_id,
				$user_id,
				$limit
			),
			ARRAY_A
		);

		foreach ( is_array( $said ) ? $said : array() as $row ) {
			$row['kind'] = 'comment';
			$rows[]      = $row;
		}

		if ( $keep( 'mention' ) ) {
			$tagged = $wpdb->get_results(
				$wpdb->prepare( // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.PreparedSQL.InterpolatedNotPrepared, WordPress.DB.DirectDatabaseQuery
					"SELECT COALESCE( NULLIF( c.user_id, 0 ), s.user_id ) AS actor_id,
					        m.created_at, m.short_id, COALESCE( c.body, '' ) AS body
					 FROM {$mentions} m
					 INNER JOIN {$shorts} s ON s.id = m.short_id
					 LEFT JOIN {$comments} c ON c.id = m.comment_id
					 WHERE m.user_id = %d
					 ORDER BY m.created_at DESC, m.id DESC
					 LIMIT %d",
					$user_id,
					$limit
				),
				ARRAY_A
			);

			foreach ( is_array( $tagged ) ? $tagged : array() as $row ) {
				if ( (int) $row['actor_id'] !== $user_id ) {
					$row['kind'] = 'mention';
					$rows[]      = $row;
				}
			}
		}

		if ( $keep( 'repost' ) ) {
			$shared = $wpdb->get_results(
				$wpdb->prepare( // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.PreparedSQL.InterpolatedNotPrepared, WordPress.DB.DirectDatabaseQuery
					"SELECT r.user_id AS actor_id, r.created_at, r.short_id, '' AS body
					 FROM {$reposts} r
					 INNER JOIN {$shorts} s ON s.id = r.short_id
					 WHERE s.user_id = %d AND r.user_id <> %d
					 ORDER BY r.created_at DESC, r.id DESC
					 LIMIT %d",
					$user_id,
					$user_id,
					$limit
				),
				ARRAY_A
			);

			foreach ( is_array( $shared ) ? $shared : array() as $row ) {
				$row['kind'] = 'repost';
				$rows[]      = $row;
			}
		}

		if ( $keep( 'comment_reply' ) ) {
			$replies = $wpdb->get_results(
				$wpdb->prepare( // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.PreparedSQL.InterpolatedNotPrepared, WordPress.DB.DirectDatabaseQuery
					"SELECT r.user_id AS actor_id, r.created_at, r.short_id, r.body
					 FROM {$comments} r
					 INNER JOIN {$comments} mine ON mine.id = r.parent_id
					 WHERE mine.user_id = %d AND r.user_id <> %d
					 ORDER BY r.created_at DESC, r.id DESC
					 LIMIT %d",
					$user_id,
					$user_id,
					$limit
				),
				ARRAY_A
			);

			foreach ( is_array( $replies ) ? $replies : array() as $row ) {
				$row['kind'] = 'comment_reply';
				$rows[]      = $row;
			}
		}

		if ( $keep( 'comment_like' ) ) {
			$cheered = $wpdb->get_results(
				$wpdb->prepare( // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.PreparedSQL.InterpolatedNotPrepared, WordPress.DB.DirectDatabaseQuery
					"SELECT cl.user_id AS actor_id, cl.created_at, c.short_id, '' AS body
					 FROM {$clikes} cl
					 INNER JOIN {$comments} c ON c.id = cl.comment_id
					 WHERE c.user_id = %d AND cl.user_id <> %d
					 ORDER BY cl.created_at DESC, cl.id DESC
					 LIMIT %d",
					$user_id,
					$user_id,
					$limit
				),
				ARRAY_A
			);

			foreach ( is_array( $cheered ) ? $cheered : array() as $row ) {
				$row['kind'] = 'comment_like';
				$rows[]      = $row;
			}
		}

		if ( $keep( 'pin' ) ) {
			$pinned = $wpdb->get_results(
				$wpdb->prepare( // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.PreparedSQL.InterpolatedNotPrepared, WordPress.DB.DirectDatabaseQuery
					"SELECT s.user_id AS actor_id, s.pinned_at AS created_at, c.short_id, c.body
					 FROM {$comments} c
					 INNER JOIN {$shorts} s ON s.id = c.short_id
					 WHERE c.user_id = %d AND c.pinned = 1 AND s.user_id <> %d AND s.pinned_at IS NOT NULL
					 ORDER BY s.pinned_at DESC
					 LIMIT %d",
					$user_id,
					$user_id,
					$limit
				),
				ARRAY_A
			);

			foreach ( is_array( $pinned ) ? $pinned : array() as $row ) {
				$row['kind'] = 'pin';
				$rows[]      = $row;
			}
		}

		// Merged here rather than in a UNION: small indexed reads beat one query
		// the planner has to sort across six tables, and this is at most a few
		// hundred rows in memory.
		if ( null !== $wanted ) {
			$rows = array_values(
				array_filter(
					$rows,
					static fn( array $row ): bool => in_array( (string) $row['kind'], $wanted, true )
				)
			);
		}

		usort(
			$rows,
			static fn( array $a, array $b ): int => strcmp( (string) $b['created_at'], (string) $a['created_at'] )
		);

		return array_slice( $rows, 0, $limit );
	}

	/* ── Statistics ──────────────────────────────────────────────────── */

	/**
	 * One account's AnimehTok numbers.
	 *
	 * Its own block, in its own units. None of this is watch time and none of
	 * it is worth a point: a short is not an episode, and counting it as one
	 * is how "izlenen bölüm" stopped meaning anything the last time two kinds
	 * of thing shared a table.
	 *
	 * @param int $user_id Account.
	 * @return array<string, int>
	 */
	public function stats( int $user_id ): array {
		global $wpdb;

		$shorts  = ShortsSchema::shorts();
		$likes   = ShortsSchema::likes();
		$follows = ShortsSchema::follows();

		$totals = $wpdb->get_row(
			$wpdb->prepare( // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.PreparedSQL.InterpolatedNotPrepared, WordPress.DB.DirectDatabaseQuery
				"SELECT COUNT(*) AS videos,
				        COALESCE(SUM(like_count), 0) AS likes,
				        COALESCE(SUM(view_count), 0) AS views,
				        COALESCE(SUM(comment_count), 0) AS comments
				 FROM {$shorts} WHERE user_id = %d AND published = 1",
				$user_id
			),
			ARRAY_A
		);

		$given = (int) $wpdb->get_var(
			$wpdb->prepare( 'SELECT COUNT(*) FROM ' . $likes . ' WHERE user_id = %d', $user_id ) // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.DirectDatabaseQuery
		);

		$followers = (int) $wpdb->get_var(
			$wpdb->prepare( 'SELECT COUNT(*) FROM ' . $follows . ' WHERE target_id = %d', $user_id ) // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.DirectDatabaseQuery
		);

		$following = (int) $wpdb->get_var(
			$wpdb->prepare( 'SELECT COUNT(*) FROM ' . $follows . ' WHERE follower_id = %d', $user_id ) // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.DirectDatabaseQuery
		);

		return array(
			'videos'         => (int) ( $totals['videos'] ?? 0 ),
			'likes_received' => (int) ( $totals['likes'] ?? 0 ),
			'likes_given'    => $given,
			'views'          => (int) ( $totals['views'] ?? 0 ),
			'comments'       => (int) ( $totals['comments'] ?? 0 ),
			'followers'      => $followers,
			'following'      => $following,
		);
	}

	/* ── Internals ───────────────────────────────────────────────────── */

	/**
	 * Rewrite a video's tag rows from its caption.
	 *
	 * @param int    $short_id    Short id.
	 * @param string $description Caption.
	 */
	private function sync_tags( int $short_id, string $description ): void {
		global $wpdb;

		$wpdb->delete( ShortsSchema::tags(), array( 'short_id' => $short_id ) ); // phpcs:ignore WordPress.DB.DirectDatabaseQuery

		$now = current_time( 'mysql', true );

		foreach ( Hashtag::tags( $description ) as $tag ) {
			$key = Hashtag::key( $tag );
			if ( '' === $key ) {
				continue;
			}

			$wpdb->insert( // phpcs:ignore WordPress.DB.DirectDatabaseQuery
				ShortsSchema::tags(),
				array(
					'short_id'   => $short_id,
					'tag'        => $tag,
					'tag_key'    => $key,
					'created_at' => $now,
				)
			);
		}
	}

	/**
	 * Insert a relation row and move the counter it belongs to.
	 *
	 * @param string $table   Relation table.
	 * @param string $column  Column naming the subject.
	 * @param int    $id      Subject id.
	 * @param int    $user_id Viewer.
	 * @param string $counter Column on the short to move.
	 * @param int    $by      How far.
	 */
	private function set_flag( string $table, string $column, int $id, int $user_id, string $counter, int $by ): bool {
		global $wpdb;

		if ( $id <= 0 || $user_id <= 0 ) {
			return false;
		}

		// The unique key is what makes this idempotent: a second like from the
		// same person fails to insert and the counter is left alone, which is
		// the whole reason the counter is safe to keep on the row.
		$inserted = $wpdb->insert( // phpcs:ignore WordPress.DB.DirectDatabaseQuery
			$table,
			array(
				$column      => $id,
				'user_id'    => $user_id,
				'created_at' => current_time( 'mysql', true ),
			)
		);

		if ( false === $inserted ) {
			return false;
		}

		$this->bump( $id, $counter, $by );

		return true;
	}

	/**
	 * Remove a relation row and move its counter back.
	 *
	 * @param string $table   Relation table.
	 * @param string $column  Column naming the subject.
	 * @param int    $id      Subject id.
	 * @param int    $user_id Viewer.
	 * @param string $counter Column on the short to move.
	 * @param int    $by      How far.
	 */
	private function clear_flag( string $table, string $column, int $id, int $user_id, string $counter, int $by ): bool {
		global $wpdb;

		$removed = $wpdb->delete( // phpcs:ignore WordPress.DB.DirectDatabaseQuery
			$table,
			array(
				$column   => $id,
				'user_id' => $user_id,
			)
		);

		if ( ! $removed ) {
			return false;
		}

		$this->bump( $id, $counter, -$by );

		return true;
	}

	/**
	 * Which of these ids the viewer has a relation row for.
	 *
	 * @param string          $table   Relation table.
	 * @param string          $column  Column naming the subject.
	 * @param array<int, int> $ids     Subject ids.
	 * @param int             $user_id Viewer.
	 * @return array<int, bool>
	 */
	private function flagged( string $table, string $column, array $ids, int $user_id ): array {
		global $wpdb;

		$ids = array_values( array_unique( array_map( 'intval', $ids ) ) );
		if ( array() === $ids ) {
			return array();
		}

		// Every value is an int by the line above, so the list is safe to
		// interpolate; %d placeholders for a variable-length list cannot be
		// built with prepare() alone.
		$list = implode( ',', $ids );

		$rows = $wpdb->get_col(
			$wpdb->prepare( // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.PreparedSQL.InterpolatedNotPrepared, WordPress.DB.DirectDatabaseQuery
				"SELECT {$column} FROM {$table} WHERE user_id = %d AND {$column} IN ({$list})",
				$user_id
			)
		);

		$out = array();
		foreach ( (array) $rows as $value ) {
			$out[ (int) $value ] = true;
		}

		return $out;
	}

	/**
	 * Move a counter on a short, never below zero.
	 *
	 * @param int    $id     Short id.
	 * @param string $column Counter.
	 * @param int    $by     How far.
	 */
	private function bump( int $id, string $column, int $by ): void {
		global $wpdb;

		// The column is chosen by this class, never by a caller, and the
		// GREATEST keeps an unsigned column from wrapping to eighteen
		// quintillion when a delete races a decrement.
		$table = ShortsSchema::shorts();

		$wpdb->query(
			$wpdb->prepare( // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.PreparedSQL.InterpolatedNotPrepared, WordPress.DB.DirectDatabaseQuery
				"UPDATE {$table} SET {$column} = GREATEST(CAST({$column} AS SIGNED) + %d, 0) WHERE id = %d",
				$by,
				$id
			)
		);
	}

	/**
	 * The same, for a comment.
	 *
	 * @param int    $id     Comment id.
	 * @param string $column Counter.
	 * @param int    $by     How far.
	 */
	private function bump_comment( int $id, string $column, int $by ): void {
		global $wpdb;

		$table = ShortsSchema::comments();

		$wpdb->query(
			$wpdb->prepare( // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.PreparedSQL.InterpolatedNotPrepared, WordPress.DB.DirectDatabaseQuery
				"UPDATE {$table} SET {$column} = GREATEST(CAST({$column} AS SIGNED) + %d, 0) WHERE id = %d",
				$by,
				$id
			)
		);
	}

	/**
	 * A page size inside the cap.
	 *
	 * @param int $limit Requested.
	 */
	private function page_size( int $limit ): int {
		return max( 1, min( $limit, self::MAX_PER_PAGE ) );
	}
}
