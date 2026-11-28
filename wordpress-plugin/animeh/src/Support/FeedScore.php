<?php
/**
 * Pure ranking, recency, diversification and exploration maths for AnimehTok For You.
 *
 * Zero WordPress and zero database dependencies so every rule is unit-tested
 * directly under `tests/run.php`.
 *
 * @package Animeh
 */

declare( strict_types = 1 );

namespace Animeh\Support;

/**
 * Pure scoring helpers for the AnimehTok feed ranker (Plan §0, Task C1 & C2).
 */
final class FeedScore {

	/** Fast swipe away (< 2 seconds). */
	public const WEIGHT_SKIP = -2.0;

	/** Explicit "Not Interested" tap. */
	public const WEIGHT_NOT_INTERESTED = -10.0;

	/** Like event weight. */
	public const WEIGHT_LIKE = 2.0;

	/** Comment event weight. */
	public const WEIGHT_COMMENT = 4.0;

	/** Save / bookmark event weight. */
	public const WEIGHT_SAVE = 5.0;

	/** Repost event weight. */
	public const WEIGHT_REPOST = 6.0;

	/** Completed watch (>= 90% of video duration). */
	public const WEIGHT_COMPLETE = 8.0;

	/** Replayed watch (loops > 0). */
	public const WEIGHT_LOOP = 12.0;

	/** Weight of user tag affinity relative to normalised global rank_score. */
	public const AFFINITY_WEIGHT = 0.6;

	/** Recency half-life in hours: 0.5^(age_hours / 72). */
	public const HALF_LIFE_HOURS = 72.0;

	/** Maximum consecutive items from the same creator in a ranked list. */
	public const MAX_SAME_CREATOR_IN_A_ROW = 2;

	/** Fraction of slots reserved for exploration (20%). */
	public const EXPLORATION_RATIO = 0.2;

	/** Watch duration below this threshold (in ms) counts as a fast skip. */
	public const SKIP_THRESHOLD_MS = 2000;

	/** Minimum watched/duration ratio for a completed watch. */
	public const COMPLETE_RATIO = 0.9;

	/** Maximum watch events accepted in a single POST /shorts/events batch. */
	public const MAX_EVENTS_PER_BATCH = 50;

	/** Maximum top tag affinity rows kept per user. */
	public const MAX_TAG_AFFINITY = 30;

	/** Maximum keyword filters allowed per user. */
	public const MAX_KEYWORD_FILTERS = 50;

	/** Maximum UTF-8 character length of a single keyword filter. */
	public const MAX_KEYWORD_LENGTH = 40;

	/** Days watch history is retained before daily cron pruning. */
	public const WATCH_RETENTION_DAYS = 180;

	/**
	 * Map of event names to plan §0 weights.
	 *
	 * @return array<string, float>
	 */
	public static function weights(): array {
		return array(
			'skip'           => self::WEIGHT_SKIP,
			'not_interested' => self::WEIGHT_NOT_INTERESTED,
			'like'           => self::WEIGHT_LIKE,
			'comment'        => self::WEIGHT_COMMENT,
			'save'           => self::WEIGHT_SAVE,
			'repost'         => self::WEIGHT_REPOST,
			'complete'       => self::WEIGHT_COMPLETE,
			'loop'           => self::WEIGHT_LOOP,
		);
	}

	/**
	 * Weight for a named engagement event (0.0 for unknown names).
	 *
	 * @param string $event Event key.
	 */
	public static function weight( string $event ): float {
		$map = self::weights();

		return $map[ strtolower( trim( $event ) ) ] ?? 0.0;
	}

	/**
	 * Classify a watch sample into `completed` and `skipped` flags.
	 *
	 * Matches Android's `WatchSample`:
	 * - `completed`: `(duration_ms > 0 && watched_ms >= 0.9 * duration_ms) || loops > 0`
	 * - `skipped`: `watched_ms < 2000` (and not already completed)
	 *
	 * @param int $watched_ms  Milliseconds watched.
	 * @param int $duration_ms Video duration in milliseconds.
	 * @param int $loops       Replay loop count.
	 * @return array{completed: bool, skipped: bool}
	 */
	public static function watch_flags( int $watched_ms, int $duration_ms, int $loops ): array {
		$watched_ms  = max( 0, $watched_ms );
		$duration_ms = max( 0, $duration_ms );
		$loops       = max( 0, $loops );

		$completed = $loops > 0 || ( $duration_ms > 0 && (float) $watched_ms >= self::COMPLETE_RATIO * (float) $duration_ms );
		$skipped   = ! $completed && $watched_ms < self::SKIP_THRESHOLD_MS;

		return array(
			'completed' => $completed,
			'skipped'   => $skipped,
		);
	}

	/**
	 * Incremental rank_score / affinity delta produced by a single watch event.
	 *
	 * Tiered per plan §0: loop (+12) > complete (+8) > partial (0) > fast skip (-2).
	 *
	 * @param int $watched_ms  Milliseconds watched.
	 * @param int $duration_ms Video duration in milliseconds.
	 * @param int $loops       Replay loop count.
	 */
	public static function event_delta( int $watched_ms, int $duration_ms, int $loops ): float {
		$flags = self::watch_flags( $watched_ms, $duration_ms, $loops );

		if ( $loops > 0 ) {
			return self::WEIGHT_LOOP;
		}

		if ( $flags['completed'] ) {
			return self::WEIGHT_COMPLETE;
		}

		if ( $flags['skipped'] ) {
			return self::WEIGHT_SKIP;
		}

		return 0.0;
	}

	/**
	 * Signed logarithmic normalisation of a video's cumulative `rank_score`.
	 *
	 * Matches the SQL expression `CASE WHEN rank_score >= 0 THEN LN(1 + rank_score) ELSE -LN(1 + ABS(rank_score)) END`.
	 *
	 * @param float $rank_score Raw cumulative rank score.
	 */
	public static function normalise_rank( float $rank_score ): float {
		if ( $rank_score >= 0.0 ) {
			return log( 1.0 + $rank_score );
		}

		return -log( 1.0 + abs( $rank_score ) );
	}

	/**
	 * Exponential recency decay: `0.5^(age_hours / 72)`.
	 *
	 * Negative ages clamp to 0 (recency = 1.0).
	 *
	 * @param float $age_hours Video age in hours.
	 */
	public static function recency( float $age_hours ): float {
		if ( $age_hours <= 0.0 ) {
			return 1.0;
		}

		return pow( 0.5, $age_hours / self::HALF_LIFE_HOURS );
	}

	/**
	 * Sum a viewer's tag affinity scores for a video's tags.
	 *
	 * @param array<int, string>   $tag_keys      Folded tag keys on the video.
	 * @param array<string, float> $user_affinity Map of tag_key => affinity score.
	 */
	public static function tag_affinity_sum( array $tag_keys, array $user_affinity ): float {
		$sum  = 0.0;
		$seen = array();

		foreach ( $tag_keys as $raw_key ) {
			$key = Hashtag::key( (string) $raw_key );
			if ( '' === $key || isset( $seen[ $key ] ) ) {
				continue;
			}
			$seen[ $key ] = true;
			if ( isset( $user_affinity[ $key ] ) ) {
				$sum += (float) $user_affinity[ $key ];
			}
		}

		return $sum;
	}

	/**
	 * Combined ranking score: `(normalise_rank(rank) + 0.6 * affinity) * recency(age_hours)`.
	 *
	 * @param float $rank_score Raw cumulative `rank_score`.
	 * @param float $affinity   Viewer tag affinity sum for this video.
	 * @param float $age_hours  Age in hours.
	 */
	public static function score( float $rank_score, float $affinity, float $age_hours ): float {
		$base = self::normalise_rank( $rank_score ) + ( self::AFFINITY_WEIGHT * $affinity );

		return $base * self::recency( $age_hours );
	}

	/**
	 * Reorder a ranked list so the same creator never appears more than
	 * `$max_same_creator_in_a_row` times consecutively, while preserving order
	 * as closely as possible.
	 *
	 * If only one creator remains at the tail, the remaining items are appended
	 * in their original relative order rather than dropped.
	 *
	 * @param array<int, array<string, mixed>> $items                    Ordered candidate items.
	 * @param int                              $max_same_creator_in_a_row Maximum consecutive streak (default 2).
	 * @param string                           $creator_key              Key identifying creator id on each row.
	 * @return array<int, array<string, mixed>>
	 */
	public static function diversify(
		array $items,
		int $max_same_creator_in_a_row = self::MAX_SAME_CREATOR_IN_A_ROW,
		string $creator_key = 'user_id'
	): array {
		$limit = max( 1, $max_same_creator_in_a_row );
		$pool  = array_values( $items );
		$out   = array();

		while ( array() !== $pool ) {
			$blocked_creator = self::trailing_streak_creator( $out, $limit, $creator_key );
			$picked_index    = null;

			if ( null === $blocked_creator ) {
				$picked_index = 0;
			} else {
				foreach ( $pool as $index => $candidate ) {
					if ( self::creator_of( $candidate, $creator_key ) !== $blocked_creator ) {
						$picked_index = $index;
						break;
					}
				}
			}

			if ( null === $picked_index ) {
				// Only the same creator remains; append remaining items without dropping any.
				foreach ( $pool as $leftover ) {
					$out[] = $leftover;
				}
				break;
			}

			$out[] = $pool[ $picked_index ];
			array_splice( $pool, $picked_index, 1 );
		}

		return $out;
	}

	/**
	 * Number of exploration slots in a list/page of length `$n`: `ceil(0.2 * n)`.
	 *
	 * @param int $n Total items.
	 */
	public static function exploration_slots( int $n ): int {
		if ( $n <= 0 ) {
			return 0;
		}

		return (int) ceil( self::EXPLORATION_RATIO * (float) $n );
	}

	/**
	 * Reserve exploration slots (`ceil(0.2 * n)`) inside a ranked candidate list.
	 *
	 * Takes items from the tail/unexplored slice of `$candidates` (preferring
	 * videos with zero or negative `tag_affinity`, newest first) and weaves
	 * them evenly into the feed without duplicating or dropping any candidate.
	 *
	 * @param array<int, array<string, mixed>> $candidates SQL-ranked candidate rows.
	 * @return array<int, array<string, mixed>>
	 */
	public static function inject_exploration( array $candidates ): array {
		$candidates = array_values( $candidates );
		$total      = count( $candidates );

		if ( $total <= 2 ) {
			return $candidates;
		}

		$slots = self::exploration_slots( $total );
		$main_count = max( 1, $total - $slots );

		$primary = array_slice( $candidates, 0, $main_count );
		$tail    = array_slice( $candidates, $main_count );

		if ( array() === $tail ) {
			return $candidates;
		}

		// Prefer unexplored (affinity <= 0) and newer items inside the exploration pool.
		usort(
			$tail,
			static function ( array $a, array $b ): int {
				$aff_a = (float) ( $a['tag_affinity'] ?? 0.0 );
				$aff_b = (float) ( $b['tag_affinity'] ?? 0.0 );
				$unex_a = $aff_a <= 0.0 ? 0 : 1;
				$unex_b = $aff_b <= 0.0 ? 0 : 1;
				if ( $unex_a !== $unex_b ) {
					return $unex_a <=> $unex_b;
				}

				$time_cmp = strcmp( (string) ( $b['created_at'] ?? '' ), (string) ( $a['created_at'] ?? '' ) );
				if ( 0 !== $time_cmp ) {
					return $time_cmp;
				}

				return (int) ( $b['id'] ?? 0 ) <=> (int) ( $a['id'] ?? 0 );
			}
		);

		// Interleave: every 5th slot (4 primary, 1 exploration).
		$out   = array();
		$p_idx = 0;
		$e_idx = 0;
		$p_len = count( $primary );
		$e_len = count( $tail );

		while ( $p_idx < $p_len || $e_idx < $e_len ) {
			for ( $i = 0; $i < 4 && $p_idx < $p_len; $i++ ) {
				$out[] = $primary[ $p_idx++ ];
			}
			if ( $e_idx < $e_len ) {
				$out[] = $tail[ $e_idx++ ];
			}
		}

		return $out;
	}

	/**
	 * Normalise a keyword filter for storage and matching.
	 *
	 * Trims outer whitespace, collapses internal runs of whitespace to a single
	 * space, and folds case safely for Turkish characters.
	 *
	 * @param string $raw Raw keyword input.
	 */
	public static function normalise_keyword( string $raw ): string {
		$clean = trim( $raw );
		$clean = preg_replace( '/\s+/u', ' ', $clean ) ?? $clean;

		// Turkish dotted/dotless I before mb_strtolower so "İZLE" -> "izle" without combining dot.
		$clean = strtr(
			$clean,
			array(
				'İ' => 'i',
				'I' => 'ı',
			)
		);

		return mb_strtolower( $clean, 'UTF-8' );
	}

	/**
	 * Validate a keyword filter value.
	 *
	 * Returns '' when valid, 'KEYWORD_REQUIRED' when empty, or
	 * 'KEYWORD_TOO_LONG' when longer than 40 UTF-8 characters.
	 *
	 * @param string $raw Raw keyword input.
	 */
	public static function validate_keyword( string $raw ): string {
		$normalised = self::normalise_keyword( $raw );

		if ( '' === $normalised ) {
			return 'KEYWORD_REQUIRED';
		}

		if ( mb_strlen( $normalised, 'UTF-8' ) > self::MAX_KEYWORD_LENGTH ) {
			return 'KEYWORD_TOO_LONG';
		}

		return '';
	}

	/**
	 * Extract creator id from a candidate item.
	 *
	 * @param array<string, mixed> $item        Candidate row.
	 * @param string               $creator_key Creator key.
	 */
	private static function creator_of( array $item, string $creator_key ): string {
		return (string) ( $item[ $creator_key ] ?? '' );
	}

	/**
	 * If the last `$limit` items in `$out` share one creator, return that creator;
	 * otherwise return null.
	 *
	 * @param array<int, array<string, mixed>> $out         Output so far.
	 * @param int                              $limit       Max consecutive streak.
	 * @param string                           $creator_key Creator key.
	 */
	private static function trailing_streak_creator( array $out, int $limit, string $creator_key ): ?string {
		$count = count( $out );
		if ( $count < $limit ) {
			return null;
		}

		$last = self::creator_of( $out[ $count - 1 ], $creator_key );
		if ( '' === $last ) {
			return null;
		}

		for ( $i = 2; $i <= $limit; $i++ ) {
			if ( self::creator_of( $out[ $count - $i ], $creator_key ) !== $last ) {
				return null;
			}
		}

		return $last;
	}
}
