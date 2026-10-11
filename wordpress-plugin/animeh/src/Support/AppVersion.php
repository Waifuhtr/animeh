<?php
/**
 * App version numbers: "0.6.7", compared part by part.
 *
 * @package Animeh
 */

declare( strict_types = 1 );

namespace Animeh\Support;

/**
 * Version strings as the Android app writes them.
 */
final class AppVersion {

	/**
	 * The version if it is one ("0.6.7", "1.2"), else empty.
	 *
	 * @param string $raw Typed value; a leading "v" is allowed.
	 */
	public static function normalise( string $raw ): string {
		$raw = ltrim( trim( $raw ), 'vV' );

		return 1 === preg_match( '/^\d{1,4}(\.\d{1,4}){0,3}$/', $raw ) ? $raw : '';
	}

	/**
	 * Negative, zero or positive, like strcmp. "0.6.10" is after "0.6.9".
	 *
	 * @param string $a First.
	 * @param string $b Second.
	 */
	public static function compare( string $a, string $b ): int {
		$left  = array_map( 'intval', explode( '.', $a ) );
		$right = array_map( 'intval', explode( '.', $b ) );
		$count = max( count( $left ), count( $right ) );

		for ( $i = 0; $i < $count; $i++ ) {
			$diff = ( $left[ $i ] ?? 0 ) <=> ( $right[ $i ] ?? 0 );
			if ( 0 !== $diff ) {
				return $diff;
			}
		}

		return 0;
	}
}
