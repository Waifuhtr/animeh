<?php
/**
 * Which browser origins may read the API.
 *
 * WordPress answers every cross-origin request by echoing the caller's
 * `Origin` back. That was fine while the only browser client was the plugin's
 * own pages; with a separate web site in front of the API, the operator gets
 * to name the sites that may read it.
 *
 * A pattern is an origin, optionally with `*` in the host:
 *
 *     https://kurobox.xyz
 *     https://*.kurobox.pages.dev
 *     https://kurobox-*.workers.dev
 *
 * `*` stands for one or more host labels (letters, digits, hyphens, dots), so
 * a Workers preview such as `kurobox-abc.account.workers.dev` matches the
 * third line. It never crosses the scheme or the port.
 *
 * WordPress-free on purpose, so tests/run.php can exercise it.
 *
 * @package Animeh
 */

declare( strict_types = 1 );

namespace Animeh\Support;

final class WebOrigins {

	/**
	 * The patterns a fresh install starts with.
	 *
	 * @var array<int, string>
	 */
	public const DEFAULTS = array(
		'https://kurobox.xyz',
		'https://www.kurobox.xyz',
		'https://*.kurobox.pages.dev',
		'https://kurobox-*.workers.dev',
	);

	/**
	 * Turn the textarea into a clean list.
	 *
	 * One pattern per line (commas and spaces also separate). Anything that
	 * is not an origin — a path, a query, a bare word — is dropped rather than
	 * half-kept: a pattern that matches nothing is safer than one that
	 * matches something nobody meant.
	 *
	 * @param string $text Raw input.
	 * @return array<int, string>
	 */
	public static function parse( string $text ): array {
		$out = array();

		foreach ( preg_split( '/[\s,]+/', strtolower( $text ) ) ?: array() as $item ) {
			$item = rtrim( trim( $item ), '/' );
			if ( '' === $item ) {
				continue;
			}

			if ( 1 !== preg_match( '#^(https?)://([a-z0-9*.-]+)(:\d{1,5})?$#', $item, $m ) ) {
				continue;
			}

			$host = $m[2];

			// A host that is all wildcard, or has an empty label, would match
			// any site at all.
			if ( '' === trim( str_replace( array( '*', '.', '-' ), '', $host ) ) || str_contains( $host, '..' ) ) {
				continue;
			}
			if ( str_starts_with( $host, '.' ) || str_ends_with( $host, '.' ) || str_ends_with( $host, '*' ) ) {
				continue;
			}

			$out[ $item ] = true;
		}

		return array_keys( $out );
	}

	/**
	 * Whether an `Origin` header value is on the list.
	 *
	 * @param string             $origin   The header, as sent.
	 * @param array<int, string> $patterns Output of [parse].
	 */
	public static function allows( string $origin, array $patterns ): bool {
		$origin = rtrim( strtolower( trim( $origin ) ), '/' );
		if ( '' === $origin || 1 !== preg_match( '#^https?://[a-z0-9.-]+(:\d{1,5})?$#', $origin ) ) {
			return false;
		}

		foreach ( $patterns as $pattern ) {
			$regex = '#^' . str_replace( '\*', '[a-z0-9-]+(?:\.[a-z0-9-]+)*', preg_quote( $pattern, '#' ) ) . '$#';
			if ( 1 === preg_match( $regex, $origin ) ) {
				return true;
			}
		}

		return false;
	}

	/**
	 * The origin (scheme, host, port) of a URL, or '' when it has none.
	 *
	 * @param string $url Any absolute URL.
	 */
	public static function origin_of( string $url ): string {
		$parts = parse_url( trim( $url ) );
		if ( ! is_array( $parts ) || empty( $parts['scheme'] ) || empty( $parts['host'] ) ) {
			return '';
		}

		$origin = strtolower( $parts['scheme'] . '://' . $parts['host'] );
		if ( ! empty( $parts['port'] ) ) {
			$origin .= ':' . (int) $parts['port'];
		}

		return $origin;
	}
}
