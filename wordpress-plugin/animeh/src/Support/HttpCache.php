<?php
/**
 * Shared-cache rules for the public catalogue.
 *
 * The host is one CPU and twenty PHP workers shared by three sites. A web
 * site in front of the API multiplies the anonymous catalogue reads, and every
 * one of them is the same answer for everybody. These rules let an edge cache
 * (Cloudflare) answer them instead:
 *
 *  - `public, max-age=0, s-maxage=N`: browsers always revalidate, the edge
 *    keeps it for N seconds.
 *  - a weak ETag over the body, so a revalidation that finds nothing changed
 *    costs a 304 and no payload.
 *  - anything sent with a token is personal and `private, no-store`.
 *
 * WordPress-free on purpose, so tests/run.php can exercise it.
 *
 * @package Animeh
 */

declare( strict_types = 1 );

namespace Animeh\Support;

final class HttpCache {

	/**
	 * Edge lifetime per public route, in seconds. First match wins.
	 *
	 * Keys are regexes over the route as WordPress matched it (the pattern,
	 * not the concrete path), without the namespace.
	 *
	 * @var array<string, int>
	 */
	private const ROUTES = array(
		'#^/catalog/home$#'      => 60,
		'#^/catalog/genres$#'    => 3600,
		'#^/catalog/sitemap$#'   => 3600,
		'#^/catalog/schedule$#'  => 300,
		'#^/catalog/works(/|$)#' => 300,
		'#^/config$#'            => 300,
	);

	/**
	 * The edge lifetime for a route, or null when the route is not cached.
	 *
	 * @param string $route The matched route pattern, e.g. `/animeh/v1/catalog/home`.
	 * @param string $prefix The namespace prefix to strip, e.g. `/animeh/v1`.
	 */
	public static function max_age( string $route, string $prefix ): ?int {
		if ( '' !== $prefix && str_starts_with( $route, $prefix ) ) {
			$route = substr( $route, strlen( $prefix ) );
		} else {
			return null;
		}

		foreach ( self::ROUTES as $pattern => $seconds ) {
			if ( 1 === preg_match( $pattern, $route ) ) {
				return $seconds;
			}
		}

		return null;
	}

	/**
	 * The `Cache-Control` value for a public response.
	 *
	 * @param int $seconds Edge lifetime.
	 */
	public static function public_header( int $seconds ): string {
		return 'public, max-age=0, s-maxage=' . max( 0, $seconds );
	}

	/**
	 * A weak validator over the encoded body.
	 *
	 * Weak because the host may compress the body on the way out, and a
	 * strong ETag on a re-encoded body is a promise the bytes no longer keep.
	 *
	 * @param string $body The JSON body.
	 */
	public static function etag( string $body ): string {
		return 'W/"' . substr( hash( 'sha256', $body ), 0, 32 ) . '"';
	}

	/**
	 * Whether an `If-None-Match` header is satisfied by this ETag.
	 *
	 * Weak comparison (RFC 9110 §13.1.2): the `W/` prefix is ignored on both
	 * sides, a list matches when any entry does, and `*` matches anything.
	 *
	 * @param string $if_none_match Header value.
	 * @param string $etag          Current ETag.
	 */
	public static function not_modified( string $if_none_match, string $etag ): bool {
		$if_none_match = trim( $if_none_match );
		if ( '' === $if_none_match || '' === $etag ) {
			return false;
		}

		if ( '*' === $if_none_match ) {
			return true;
		}

		$want = self::opaque( $etag );

		foreach ( explode( ',', $if_none_match ) as $candidate ) {
			if ( self::opaque( $candidate ) === $want ) {
				return true;
			}
		}

		return false;
	}

	/**
	 * An entity tag without its weakness marker or surrounding space.
	 *
	 * @param string $tag Tag.
	 */
	private static function opaque( string $tag ): string {
		$tag = trim( $tag );
		if ( str_starts_with( $tag, 'W/' ) || str_starts_with( $tag, 'w/' ) ) {
			$tag = substr( $tag, 2 );
		}

		return $tag;
	}
}
