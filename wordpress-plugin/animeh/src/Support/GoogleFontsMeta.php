<?php
/**
 * Reading the Google Fonts repository's family metadata.
 *
 * @package Animeh
 */

declare(strict_types=1);

namespace Animeh\Support;

/**
 * Pure helpers for finding a family in github.com/google/fonts.
 *
 * Every family there lives in `<license>/<slug>/` with a `METADATA.pb` text
 * protobuf naming the family and each of its files. Everything in that
 * repository is published under the OFL, Apache or UFL licences, all of which
 * allow redistribution — which is the reason this source, and no other, is
 * fetched from automatically.
 */
final class GoogleFontsMeta {

	/**
	 * Licence folders, most common first.
	 */
	public const LICENSE_DIRS = array( 'ofl', 'apache', 'ufl' );

	/**
	 * The repository's folder name for a family: lowercase letters and digits.
	 *
	 * "Open Sans" → "opensans", "M PLUS Rounded 1c" → "mplusrounded1c".
	 *
	 * @param string $family Family name.
	 */
	public static function slug( string $family ): string {
		return (string) preg_replace( '/[^a-z0-9]/', '', strtolower( $family ) );
	}

	/**
	 * Parse the fields of METADATA.pb this code needs.
	 *
	 * @param string $text METADATA.pb contents.
	 * @return array{name: string, license: string, fonts: array<int, array{style: string, weight: int, filename: string}>}
	 */
	public static function parse( string $text ): array {
		$name    = '';
		$license = '';
		$fonts   = array();
		$current = null;

		foreach ( preg_split( '/\r\n|\r|\n/', $text ) ?: array() as $line ) {
			$line = trim( $line );

			if ( 'fonts {' === $line ) {
				$current = array(
					'style'    => 'normal',
					'weight'   => 400,
					'filename' => '',
				);
				continue;
			}

			if ( '}' === $line ) {
				if ( null !== $current && '' !== $current['filename'] ) {
					$fonts[] = $current;
				}
				$current = null;
				continue;
			}

			if ( ! preg_match( '/^([a-z_]+):\s*(.+)$/', $line, $m ) ) {
				continue;
			}

			$key   = $m[1];
			$value = trim( $m[2] );
			if ( str_starts_with( $value, '"' ) && str_ends_with( $value, '"' ) ) {
				$value = stripcslashes( substr( $value, 1, -1 ) );
			}

			if ( null !== $current ) {
				if ( 'style' === $key ) {
					$current['style'] = $value;
				} elseif ( 'weight' === $key ) {
					$current['weight'] = (int) $value;
				} elseif ( 'filename' === $key ) {
					$current['filename'] = $value;
				}
				continue;
			}

			if ( 'name' === $key && '' === $name ) {
				$name = $value;
			} elseif ( 'license' === $key ) {
				$license = $value;
			}
		}

		return array(
			'name'    => $name,
			'license' => $license,
			'fonts'   => $fonts,
		);
	}

	/**
	 * The one file to fetch for a family: upright, weight closest to 400.
	 *
	 * One file rather than the whole family because the library resolves a
	 * family to a single file, and libass synthesises bold and italic from
	 * the regular face. Most families here are variable fonts anyway, where
	 * the upright file already carries every weight.
	 *
	 * The filename must be a plain file name: it is put into a URL path.
	 *
	 * @param array<int, array{style: string, weight: int, filename: string}> $fonts Parsed files.
	 */
	public static function regular_file( array $fonts ): ?string {
		$best  = null;
		$score = PHP_INT_MAX;

		foreach ( $fonts as $font ) {
			$filename = (string) $font['filename'];
			if ( ! preg_match( '/^[A-Za-z0-9_\-\[\],.]+\.(ttf|otf)$/', $filename ) ) {
				continue;
			}

			$distance = abs( (int) $font['weight'] - 400 ) + ( 'normal' === $font['style'] ? 0 : 1000 );
			if ( $distance < $score ) {
				$score = $distance;
				$best  = $filename;
			}
		}

		return $best;
	}
}
