<?php
/**
 * How much watching a user can claim, measured against the clock.
 *
 * The player reports "seconds genuinely played" and, until this existed, the
 * server took that number at its word. A script that posted `watched = 1440`
 * for every episode in the catalogue finished the whole catalogue in a
 * second, topped every leaderboard and bought every frame in the shop.
 *
 * The cure is not to distrust the player — it is the only thing that knows
 * what was played — but to bound it by something the client does not
 * control: wall time on the server. Each account has a bucket of watchable
 * seconds that refills at [RATE] per real second, up to [CAP]. A report can
 * add at most what is in the bucket.
 *
 * One bucket per account rather than per episode, because the abuse is
 * parallel: a per-episode limit still lets a hundred episodes "play" at once.
 *
 * Pure arithmetic, so the rules can be tested without a database.
 *
 * @package Animeh
 */

declare( strict_types = 1 );

namespace Animeh\Support;

/**
 * Token bucket over watched seconds.
 */
final class WatchBudget {

	/**
	 * Seconds of credit earned per real second.
	 *
	 * Above one because the player has a 2× speed and a viewer may well use
	 * it; a little above two so a report that arrives late, together with the
	 * next one, is not clipped.
	 */
	public const RATE = 2.5;

	/**
	 * Most credit that can be stored.
	 *
	 * Four hours. Large because progress is also reported late: an episode
	 * watched on a train is synced in one go when the signal comes back, and
	 * that report has to fit. Bounded because an account that sat idle for a
	 * month must not be able to claim a month of watching in one request.
	 */
	public const CAP = 14400.0;

	/**
	 * What a brand-new account starts with.
	 *
	 * Half an hour: the first episode on a fresh install plays normally, but a
	 * freshly registered account cannot cash in the full cap straight away.
	 */
	public const INITIAL = 1800.0;

	/**
	 * Shortest an anime episode may claim to be, in seconds.
	 *
	 * A report of `duration = 5` would otherwise make five seconds a finished
	 * episode. Nothing in the catalogue is shorter than a minute.
	 */
	public const MIN_EPISODE_SECONDS = 60;

	/**
	 * Most finished episodes and chapters paid for in one day.
	 *
	 * Generous for a person — sixty episodes is a full day of nothing else —
	 * and a ceiling for a script.
	 */
	public const DAILY_PAID_FINISHES = 60;

	/**
	 * The bucket after time has passed.
	 *
	 * @param float $budget What was left at the last report.
	 * @param int   $last   When that was, Unix seconds. Zero for never.
	 * @param int   $now    Now.
	 */
	public static function refill( float $budget, int $last, int $now ): float {
		if ( $last <= 0 ) {
			return self::INITIAL;
		}

		// A clock that went backwards credits nothing rather than draining.
		$elapsed = max( 0, $now - $last );

		return min( self::CAP, max( 0.0, $budget ) + $elapsed * self::RATE );
	}

	/**
	 * How many of the claimed seconds may be credited.
	 *
	 * @param int   $claimed Increase the client reported, seconds.
	 * @param float $budget  What is in the bucket.
	 */
	public static function grant( int $claimed, float $budget ): int {
		if ( $claimed <= 0 ) {
			return 0;
		}

		return (int) min( $claimed, max( 0, (int) floor( $budget ) ) );
	}

	/**
	 * The length completion is measured against.
	 *
	 * The client's number stands for anime — the catalogue's own is often an
	 * estimate and the player knows the real one — but never below a floor.
	 * For a chapter the server counts the pages itself, and for a novel it
	 * estimated the reading time when the text was saved: in both cases the
	 * server knows better than the client, so the client is not asked.
	 *
	 * @param string $kind     Work kind.
	 * @param int    $reported What the client said, seconds or pages.
	 * @param int    $known    What the server knows: page count for a chapter,
	 *                         reading seconds for a novel chapter, 0 if nothing.
	 */
	public static function effective_duration( string $kind, int $reported, int $known ): int {
		if ( ( 'manga' === $kind || 'novel' === $kind ) && $known > 0 ) {
			return $known;
		}

		// Zero stays zero — "not measured yet" — so nothing completes against
		// the floor before the player has said anything.
		if ( 'anime' === $kind && $reported > 0 ) {
			return max( self::MIN_EPISODE_SECONDS, $reported );
		}

		return max( 0, $reported );
	}
}
