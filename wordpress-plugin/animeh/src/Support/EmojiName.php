<?php
/**
 * The short name an emoji is typed as, between colons: `:kedi_gulen:`.
 *
 * Kept free of WordPress so it can be tested on its own.
 *
 * @package Animeh
 */

declare( strict_types = 1 );

namespace Animeh\Support;

/**
 * Shortcode rules for custom emojis.
 */
final class EmojiName {

	public const MIN_LENGTH = 2;

	public const MAX_LENGTH = 32;

	/**
	 * A shortcode made from whatever was typed or whatever the file was called.
	 *
	 * Lowercase ASCII letters, digits and underscores: what fits between two
	 * colons in a chat line without being mistaken for something else.
	 * Turkish letters are folded to their plain forms rather than dropped, so
	 * `Gülen Kedi.gif` becomes `gulen_kedi`, not `glen_kedi`.
	 *
	 * @param string $raw Typed name or file name (an extension is removed).
	 * @return string Empty when nothing usable is left.
	 */
	public static function normalise( string $raw ): string {
		$raw = trim( $raw );
		$raw = trim( $raw, ':' );
		$raw = (string) preg_replace( '/\.(png|gif|webp|apng)$/i', '', $raw );

		$raw = strtr(
			$raw,
			array(
				'ç' => 'c', 'Ç' => 'c', 'ğ' => 'g', 'Ğ' => 'g', 'ı' => 'i', 'İ' => 'i',
				'ö' => 'o', 'Ö' => 'o', 'ş' => 's', 'Ş' => 's', 'ü' => 'u', 'Ü' => 'u',
			)
		);

		$raw = strtolower( $raw );
		$raw = (string) preg_replace( '/[^a-z0-9_]+/', '_', $raw );
		$raw = (string) preg_replace( '/_+/', '_', $raw );
		$raw = trim( $raw, '_' );
		$raw = substr( $raw, 0, self::MAX_LENGTH );
		$raw = rtrim( $raw, '_' );

		// A letter somewhere: `:30:` would read as part of a time, "10:30:15".
		if ( 1 !== preg_match( '/[a-z]/', $raw ) ) {
			return '';
		}

		return strlen( $raw ) >= self::MIN_LENGTH ? $raw : '';
	}

	/**
	 * Whether a name is already in the stored shape.
	 *
	 * @param string $name Candidate.
	 */
	public static function valid( string $name ): bool {
		return 1 === preg_match( '/^[a-z0-9_]{' . self::MIN_LENGTH . ',' . self::MAX_LENGTH . '}$/', $name )
			&& 1 === preg_match( '/[a-z]/', $name );
	}
}
