<?php
/**
 * `@name` mentions inside a caption or a comment.
 *
 * Like Hashtag, this is pure: no WordPress, no database. The app highlights
 * the same spans the server resolves, so both sides fold a handle with the
 * same Turkish rules — "@İrem" and "@irem" are the same account, and
 * "@Kaan_7" keeps its underscore because a username may carry one.
 *
 * @package Animeh
 */

namespace Animeh\Support;

// No `defined( 'ABSPATH' ) || exit` here on purpose: like Hashtag, this class
// is loaded by the WordPress-free test runner (tests/run.php), and that guard
// would end that process silently with a zero exit code.

final class Mention {

	/**
	 * Most mentions taken from one body.
	 *
	 * The same ceiling hashtags have: past this many the rest are text, and
	 * one comment cannot ring twenty phones.
	 */
	public const MAX = 20;

	/**
	 * `@name`, but not the `@` in an email address.
	 *
	 * The look-behind is the whole point: "kaan@example.com" is an address,
	 * not a mention of "example.com", so a `@` directly after a letter, a
	 * digit, an underscore or a dot does not start a handle.
	 */
	private const PATTERN = '/(?<![\p{L}\p{N}_.])@([\p{L}\p{N}_.]+)/u';

	/**
	 * Every handle in a body, folded, without repeats.
	 *
	 * @param string $text Caption or comment as typed.
	 * @return array<int, string>
	 */
	public static function handles( string $text ): array {
		if ( ! preg_match_all( self::PATTERN, $text, $matches ) ) {
			return array();
		}

		$out = array();

		foreach ( $matches[1] as $raw ) {
			// A sentence ends with a full stop right after the name, and a
			// name never does: "@İrem." is "@İrem". Underscores stay.
			$handle = rtrim( $raw, '.' );

			if ( '' === $handle ) {
				continue;
			}

			$handle = self::fold( $handle );

			if ( '' === $handle || in_array( $handle, $out, true ) ) {
				continue;
			}

			$out[] = $handle;

			if ( count( $out ) >= self::MAX ) {
				break;
			}
		}

		return $out;
	}

	/**
	 * The form a handle is looked up by.
	 *
	 * Turkish again: `İ` lowercases to `i` plus a combining dot under the
	 * default rules, so the map is applied before folding, exactly as
	 * Hashtag::key() does it. Unlike a tag, `_` and `.` survive because a
	 * login may contain them.
	 *
	 * @param string $handle Handle as written, without the `@`.
	 */
	public static function fold( string $handle ): string {
		$value = strtr(
			$handle,
			array(
				'İ' => 'i',
				'I' => 'i',
				'ı' => 'i',
				'Ş' => 's',
				'ş' => 's',
				'Ğ' => 'g',
				'ğ' => 'g',
				'Ü' => 'u',
				'ü' => 'u',
				'Ö' => 'o',
				'ö' => 'o',
				'Ç' => 'c',
				'ç' => 'c',
			)
		);

		$value = mb_strtolower( $value, 'UTF-8' );
		$value = preg_replace( '/[^\p{L}\p{N}_.]+/u', '', $value ) ?? '';

		return rtrim( $value, '.' );
	}
}
