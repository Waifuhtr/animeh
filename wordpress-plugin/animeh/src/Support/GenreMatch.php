<?php
/**
 * What to look for in a work's `genres` column to find one genre.
 *
 * The column is a JSON array written by `wp_json_encode`, whose default
 * flags escape every non-ASCII letter and every slash: "Tek kadın" is stored
 * as `"Tek kadın"`, "Sci-Fi/Fantasy" as `"Sci-Fi\/Fantasy"`. A filter
 * that looked for the name as written found every ASCII genre and none of the
 * Turkish ones — the genre list offered "Tek kadın" (17 works) and choosing
 * it returned nothing. Rows written with JSON_UNESCAPED_UNICODE (or by hand)
 * hold the plain form, so both are searched.
 *
 * Each needle is quoted, so "Action" does not also match "Action Adventure".
 *
 * WordPress-free on purpose, so tests/run.php can exercise it.
 *
 * @package Animeh
 */

declare( strict_types = 1 );

namespace Animeh\Support;

final class GenreMatch {

	/**
	 * The quoted forms a genre can take inside the stored JSON.
	 *
	 * @param string $genre Genre name as the client sent it.
	 * @return array<int, string> One or two needles, plain first.
	 */
	public static function needles( string $genre ): array {
		$plain   = '"' . $genre . '"';
		$escaped = json_encode( $genre );

		if ( ! is_string( $escaped ) || $escaped === $plain ) {
			return array( $plain );
		}

		return array( $plain, $escaped );
	}
}
