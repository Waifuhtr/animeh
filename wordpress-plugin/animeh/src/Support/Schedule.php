<?php
/**
 * Publish-time bounds for a scheduled video.
 *
 * Pure and WordPress-free so the limits can be exercised in the unit suite,
 * where no MINUTE_IN_SECONDS exists and no clock is being waited on.
 *
 * @package Animeh
 */

declare( strict_types = 1 );

namespace Animeh\Support;

/**
 * Turns a requested publish time into the UTC MySQL form, or rejects it.
 */
final class Schedule {

	/**
	 * Soonest a video may open: ten minutes out, so the upload finishes first.
	 */
	public const MIN_AHEAD = 600;

	/**
	 * Furthest out: thirty days, so a typo in the year is caught here.
	 */
	public const MAX_AHEAD = 2592000;

	/**
	 * Normalise a requested publish time.
	 *
	 * @param string $value ISO 8601 or a MySQL datetime, as sent by the app.
	 * @param int    $now   Current Unix time.
	 * @return string|null The UTC MySQL datetime, or null when out of bounds.
	 */
	public static function normalize( string $value, int $now ): ?string {
		$timestamp = strtotime( $value );

		if ( false === $timestamp ) {
			return null;
		}

		if ( $timestamp < $now + self::MIN_AHEAD || $timestamp > $now + self::MAX_AHEAD ) {
			return null;
		}

		return gmdate( 'Y-m-d H:i:s', $timestamp );
	}
}
