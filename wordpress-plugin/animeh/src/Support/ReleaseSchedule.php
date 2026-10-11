<?php
/**
 * Which weekday a series comes out on, worked out from when it did.
 *
 * Nothing in the catalogue records a broadcast day; what it records is when
 * each episode went up. A weekly series puts its episodes up on the same day
 * most weeks, so the most common weekday among the latest few is the day, and
 * the next one is a week after the last.
 *
 * @package Animeh
 */

declare( strict_types = 1 );

namespace Animeh\Support;

/**
 * Weekday guessing, free of WordPress.
 */
final class ReleaseSchedule {

	/** How many of the newest episodes vote on the day. */
	public const SAMPLE = 4;

	/**
	 * The weekday and the next expected date.
	 *
	 * @param string[] $dates 'Y-m-d H:i:s', any order.
	 * @param string   $today 'Y-m-d'.
	 * @return array{weekday: int, next: string, last: string}|null Weekday 1 (Monday) to 7 (Sunday); null with nothing usable.
	 */
	public static function guess( array $dates, string $today ): ?array {
		$stamps = array();
		foreach ( $dates as $date ) {
			$stamp = strtotime( (string) $date . ' UTC' );
			if ( false !== $stamp && $stamp > 946684800 ) {
				$stamps[] = $stamp;
			}
		}

		if ( array() === $stamps ) {
			return null;
		}

		rsort( $stamps );
		$recent = array_slice( $stamps, 0, self::SAMPLE );

		$votes = array();
		foreach ( $recent as $stamp ) {
			$day           = (int) gmdate( 'N', $stamp );
			$votes[ $day ] = ( $votes[ $day ] ?? 0 ) + 1;
		}

		// Most votes; on a tie, the day of the most recent episode.
		$latest_day = (int) gmdate( 'N', $recent[0] );
		$weekday    = $latest_day;
		$best       = $votes[ $latest_day ];
		foreach ( $votes as $day => $count ) {
			if ( $count > $best ) {
				$best    = $count;
				$weekday = (int) $day;
			}
		}

		// The first such weekday after the last episode, and not in the past.
		$from = max( strtotime( gmdate( 'Y-m-d', $recent[0] ) . ' UTC' ) + 86400, (int) strtotime( $today . ' UTC' ) );
		$next = $from;
		while ( (int) gmdate( 'N', $next ) !== $weekday ) {
			$next += 86400;
		}

		return array(
			'weekday' => $weekday,
			'next'    => gmdate( 'Y-m-d', $next ),
			'last'    => gmdate( 'Y-m-d', $recent[0] ),
		);
	}

	/**
	 * Where a recap period starts.
	 *
	 * @param string $period 'month' or 'year'.
	 * @param int    $now    Unix time.
	 * @return string 'Y-m-d H:i:s' (UTC).
	 */
	public static function period_start( string $period, int $now ): string {
		return 'year' === $period
			? gmdate( 'Y-01-01 00:00:00', $now )
			: gmdate( 'Y-m-01 00:00:00', $now );
	}
}
