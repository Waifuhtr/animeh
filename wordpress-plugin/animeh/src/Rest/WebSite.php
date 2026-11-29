<?php
/**
 * Everything the separate web site (KuroBox) needs from the API's edges.
 *
 * Four concerns, all about requests that come from a browser on another
 * origin rather than from the app:
 *
 *  1. CORS. WordPress echoes any `Origin`. With an allow-list saved here only
 *     the listed sites get CORS headers; an empty list keeps WordPress's
 *     behaviour exactly.
 *  2. Edge caching of the public catalogue: `Cache-Control` + weak ETag, and
 *     a bodiless 304 when the client already has the current version.
 *  3. Links. A request marked `X-Animeh-Client: web` gets links (password
 *     reset, room invite) pointing at the web site instead of this host.
 *  4. The client address behind a Cloudflare proxy, for the sign-in limit —
 *     believed only with the operator's proxy key.
 *
 * @package Animeh
 */

declare( strict_types = 1 );

namespace Animeh\Rest;

use Animeh\Support\CloudflareIp;
use Animeh\Support\HttpCache;
use Animeh\Support\PublicUrl;
use Animeh\Support\WebOrigins;
use WP_REST_Request;
use WP_REST_Response;
use WP_REST_Server;

final class WebSite {

	/** Allowed origins, as the list [WebOrigins::parse] produced. */
	public const ORIGINS_OPTION = 'animeh_web_origins';

	/** The web site's address. */
	public const URL_OPTION = 'animeh_web_url';

	/** HMAC of the proxy key; the key itself is never stored. */
	public const PROXY_KEY_OPTION = 'animeh_web_proxy_key';

	/** The web site a fresh install points at. */
	public const DEFAULT_URL = 'https://kurobox.xyz';

	/** The header a web client marks its requests with. */
	public const CLIENT_HEADER = 'X-Animeh-Client';

	/** The header a trusted proxy proves itself with. */
	public const PROXY_HEADER = 'X-Animeh-Proxy-Key';

	/** Where on the web site a password reset link lands. */
	public const RESET_PATH = '/sifre-sifirla';

	/** Where on the web site a room invite lands. */
	public const ROOM_PATH = '/oda/';

	/**
	 * Set while a password reset is being started for a web client, so the
	 * mail filter knows to rewrite the link.
	 *
	 * @var bool
	 */
	private static bool $web_reset = false;

	/**
	 * Hook in.
	 */
	public static function register(): void {
		// After rest_api_default_filters (priority 10), which is what attaches
		// WordPress's own CORS sender.
		add_action( 'rest_api_init', array( self::class, 'replace_cors' ), 99 );

		add_filter( 'rest_allowed_cors_headers', array( self::class, 'allowed_headers' ) );
		add_filter( 'rest_exposed_cors_headers', array( self::class, 'exposed_headers' ) );

		// Late, so `_fields` filtering (priority 10) has already shaped the body
		// the ETag describes.
		add_filter( 'rest_post_dispatch', array( self::class, 'cache_headers' ), 99, 3 );
		add_filter( 'rest_pre_serve_request', array( self::class, 'serve_not_modified' ), 99, 2 );

		add_filter( 'retrieve_password_message', array( self::class, 'reset_message' ), 20, 4 );
	}

	// ------------------------------------------------------------------
	// Settings.
	// ------------------------------------------------------------------

	/**
	 * The allowed origins. The defaults until an operator saves the screen;
	 * an empty saved list means "echo any origin", as WordPress does.
	 *
	 * @return array<int, string>
	 */
	public static function origins(): array {
		$stored = get_option( self::ORIGINS_OPTION, null );

		if ( null === $stored || false === $stored ) {
			return WebOrigins::DEFAULTS;
		}

		return is_array( $stored ) ? array_values( array_map( 'strval', $stored ) ) : array();
	}

	/**
	 * Save the origin list from the settings textarea.
	 *
	 * @param string $text Raw text.
	 * @return array<int, string>
	 */
	public static function save_origins( string $text ): array {
		$list = WebOrigins::parse( $text );
		update_option( self::ORIGINS_OPTION, $list, true );

		return $list;
	}

	/**
	 * The web site's address, without a trailing slash; '' when cleared.
	 */
	public static function url(): string {
		$stored = get_option( self::URL_OPTION, null );

		if ( null === $stored || false === $stored ) {
			return self::DEFAULT_URL;
		}

		return untrailingslashit( (string) $stored );
	}

	/**
	 * Save the web site's address. Anything that is not an http(s) URL clears it.
	 *
	 * @param string $raw Submitted value.
	 */
	public static function save_url( string $raw ): string {
		$clean = '' === trim( $raw ) ? '' : untrailingslashit( PublicUrl::http( $raw, '' ) );
		update_option( self::URL_OPTION, $clean, true );

		return $clean;
	}

	/**
	 * Whether a proxy key is configured.
	 */
	public static function has_proxy_key(): bool {
		return '' !== (string) get_option( self::PROXY_KEY_OPTION, '' );
	}

	/**
	 * Store a new proxy key (only its HMAC), or remove it with ''.
	 *
	 * @param string $key Plain key.
	 */
	public static function save_proxy_key( string $key ): void {
		$key = trim( $key );
		update_option( self::PROXY_KEY_OPTION, '' === $key ? '' : self::digest( $key ), false );
	}

	/**
	 * A fresh random key, for the "generate" button.
	 */
	public static function generate_proxy_key(): string {
		return 'akp_' . bin2hex( random_bytes( 24 ) );
	}

	/**
	 * The stored form of a key.
	 *
	 * @param string $key Plain key.
	 */
	private static function digest( string $key ): string {
		return hash_hmac( 'sha256', $key, wp_salt( 'auth' ) );
	}

	// ------------------------------------------------------------------
	// Requests.
	// ------------------------------------------------------------------

	/**
	 * Whether the current request says it comes from the web site.
	 */
	public static function is_web_request(): bool {
		$value = isset( $_SERVER['HTTP_X_ANIMEH_CLIENT'] ) ? strtolower( trim( (string) wp_unslash( $_SERVER['HTTP_X_ANIMEH_CLIENT'] ) ) ) : '';

		return 'web' === $value && '' !== self::url();
	}

	/**
	 * A web-site link for a path, e.g. `/oda/ABC123`.
	 *
	 * @param string $path Path starting with a slash.
	 */
	public static function link( string $path ): string {
		return self::url() . $path;
	}

	/**
	 * The address the sign-in limit counts against.
	 *
	 * `REMOTE_ADDR`, unless the request came from Cloudflare's network *and*
	 * carries the proxy key — then the visitor's address from
	 * `CF-Connecting-IP`. Without the key every visitor behind a proxy would
	 * share one counter; without the network check the header would be the
	 * caller's to choose.
	 */
	public static function client_ip(): string {
		$remote = isset( $_SERVER['REMOTE_ADDR'] ) ? sanitize_text_field( wp_unslash( (string) $_SERVER['REMOTE_ADDR'] ) ) : 'unknown';

		$stored = (string) get_option( self::PROXY_KEY_OPTION, '' );
		if ( '' === $stored || ! CloudflareIp::contains( $remote ) ) {
			return $remote;
		}

		$presented = isset( $_SERVER['HTTP_X_ANIMEH_PROXY_KEY'] ) ? trim( (string) wp_unslash( $_SERVER['HTTP_X_ANIMEH_PROXY_KEY'] ) ) : '';
		if ( '' === $presented || ! hash_equals( $stored, self::digest( $presented ) ) ) {
			return $remote;
		}

		$visitor = isset( $_SERVER['HTTP_CF_CONNECTING_IP'] ) ? trim( (string) wp_unslash( $_SERVER['HTTP_CF_CONNECTING_IP'] ) ) : '';

		return CloudflareIp::valid( $visitor ) ? $visitor : $remote;
	}

	// ------------------------------------------------------------------
	// CORS.
	// ------------------------------------------------------------------

	/**
	 * Swap WordPress's CORS sender for one that honours the allow-list.
	 */
	public static function replace_cors(): void {
		if ( false !== has_filter( 'rest_pre_serve_request', 'rest_send_cors_headers' ) ) {
			remove_filter( 'rest_pre_serve_request', 'rest_send_cors_headers' );
			add_filter( 'rest_pre_serve_request', array( self::class, 'send_cors' ) );
		}
	}

	/**
	 * Send CORS headers when the origin is allowed.
	 *
	 * @param mixed $value Whether the request has been served.
	 * @return mixed
	 */
	public static function send_cors( $value ) {
		$origin = (string) get_http_origin();

		if ( '' === $origin || self::origin_allowed( $origin ) ) {
			return rest_send_cors_headers( $value );
		}

		// Not allowed: no CORS headers, so the browser keeps the response
		// from the page. The request itself still ran — CORS is enforced by
		// the browser, which is why nothing here is an access check.
		if ( ! headers_sent() ) {
			header( 'Vary: Origin', false );
		}

		return $value;
	}

	/**
	 * Whether an origin may read responses.
	 *
	 * @param string $origin `Origin` header.
	 */
	public static function origin_allowed( string $origin ): bool {
		$list = self::origins();
		if ( array() === $list ) {
			return true;
		}

		// The site's own pages (admin, the tok/ page) always may.
		$own = array_filter(
			array(
				WebOrigins::origin_of( home_url() ),
				WebOrigins::origin_of( site_url() ),
			)
		);

		return WebOrigins::allows( $origin, array_merge( $list, array_values( $own ) ) );
	}

	/**
	 * Request headers a web client may send.
	 *
	 * @param array<int, string> $headers WordPress's list.
	 * @return array<int, string>
	 */
	public static function allowed_headers( $headers ): array {
		$headers   = is_array( $headers ) ? $headers : array();
		$headers[] = self::CLIENT_HEADER;
		$headers[] = 'If-None-Match';

		return array_values( array_unique( $headers ) );
	}

	/**
	 * Response headers a web client may read.
	 *
	 * @param array<int, string> $headers WordPress's list.
	 * @return array<int, string>
	 */
	public static function exposed_headers( $headers ): array {
		$headers   = is_array( $headers ) ? $headers : array();
		$headers[] = 'ETag';

		return array_values( array_unique( $headers ) );
	}

	// ------------------------------------------------------------------
	// Caching.
	// ------------------------------------------------------------------

	/**
	 * Cache headers for the public catalogue, and the 304 when nothing changed.
	 *
	 * @param mixed           $result  Response.
	 * @param WP_REST_Server  $server  Server.
	 * @param WP_REST_Request $request Request.
	 * @return mixed
	 */
	public static function cache_headers( $result, $server, $request ) {
		if ( ! $result instanceof WP_REST_Response || ! $request instanceof WP_REST_Request ) {
			return $result;
		}

		if ( 'GET' !== $request->get_method() || 200 !== $result->get_status() ) {
			return $result;
		}

		$seconds = HttpCache::max_age( (string) $result->get_matched_route(), '/' . FontsController::NAMESPACE );
		if ( null === $seconds ) {
			return $result;
		}

		// Anything personal is nobody else's to keep: a token or a WordPress
		// session means the body may hold this user's favourites or progress.
		if ( '' !== Auth::presented_token() || is_user_logged_in() ) {
			$result->header( 'Cache-Control', 'private, no-store' );

			return $result;
		}

		$etag = HttpCache::etag( (string) wp_json_encode( $result->get_data() ) );

		$result->header( 'Cache-Control', HttpCache::public_header( $seconds ) );
		$result->header( 'ETag', $etag );
		$result->header( 'Vary', 'Origin, Authorization' );

		$if_none_match = (string) $request->get_header( 'if_none_match' );
		if ( HttpCache::not_modified( $if_none_match, $etag ) ) {
			$not_modified = new WP_REST_Response( null, 304 );
			foreach ( $result->get_headers() as $name => $value ) {
				$not_modified->header( $name, $value );
			}
			$not_modified->set_matched_route( $result->get_matched_route() );

			return $not_modified;
		}

		return $result;
	}

	/**
	 * A 304 carries no body; tell WordPress the request is served.
	 *
	 * @param mixed $served Whether already served.
	 * @param mixed $result Response.
	 * @return mixed
	 */
	public static function serve_not_modified( $served, $result ) {
		if ( $result instanceof WP_REST_Response && 304 === $result->get_status() ) {
			return true;
		}

		return $served;
	}

	// ------------------------------------------------------------------
	// Links.
	// ------------------------------------------------------------------

	/**
	 * Mark the password reset being started as a web one.
	 *
	 * @param bool $on Whether the current reset is for a web client.
	 */
	public static function mark_web_reset( bool $on ): void {
		self::$web_reset = $on;
	}

	/**
	 * Point the reset e-mail's link at the web site, for web requests.
	 *
	 * @param string $message    Mail body.
	 * @param string $key        Reset key.
	 * @param string $user_login Login.
	 * @return string
	 */
	public static function reset_message( $message, $key = '', $user_login = '' ): string {
		$message = (string) $message;

		if ( ! self::$web_reset || '' === (string) $key || '' === self::url() ) {
			return $message;
		}

		$link = self::link( self::RESET_PATH ) . '?key=' . rawurlencode( (string) $key ) . '&login=' . rawurlencode( (string) $user_login );

		$rewritten = preg_replace( '#\S*wp-login\.php\?action=rp\S*#', $link, $message );

		return is_string( $rewritten ) ? $rewritten : $message;
	}
}
