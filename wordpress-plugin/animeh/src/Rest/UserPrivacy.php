<?php
/**
 * Keeps account names from being listed to the public.
 *
 * WordPress hands the user list to anyone who asks: `/wp-json/wp/v2/users`
 * answers signed out with every author's login slug, `/?author=1` redirects
 * to `/author/<login>/`, the users sitemap lists them, and oEmbed names the
 * author of every post. The login is half of what a password guess needs,
 * and on this site the first account is the administrator.
 *
 * None of it is used by the app, which has its own profile endpoints, so it
 * is closed for everybody who cannot already list users in the dashboard.
 *
 * @package Animeh
 */

declare( strict_types = 1 );

namespace Animeh\Rest;

/**
 * Hooks that hide the WordPress user list.
 */
final class UserPrivacy {

	/**
	 * Attach the hooks.
	 */
	public static function register(): void {
		add_filter( 'rest_endpoints', array( self::class, 'filter_endpoints' ) );
		add_filter( 'wp_sitemaps_add_provider', array( self::class, 'filter_sitemap_provider' ), 10, 2 );
		add_filter( 'oembed_response_data', array( self::class, 'filter_oembed' ) );
		add_action( 'template_redirect', array( self::class, 'block_author_scan' ), 0 );
	}

	/**
	 * Drop the user routes for callers who could not list users anyway.
	 *
	 * `/wp/v2/users/me` is kept for signed-in people: the block editor asks
	 * it who is editing, and it only ever describes the caller.
	 *
	 * @param array<string, mixed> $endpoints Registered routes.
	 * @return array<string, mixed>
	 */
	public static function filter_endpoints( $endpoints ) {
		if ( ! is_array( $endpoints ) || current_user_can( 'list_users' ) ) {
			return $endpoints;
		}

		foreach ( array_keys( $endpoints ) as $route ) {
			if ( ! is_string( $route ) || 0 !== strpos( $route, '/wp/v2/users' ) ) {
				continue;
			}

			if ( '/wp/v2/users/me' === $route && is_user_logged_in() ) {
				continue;
			}

			unset( $endpoints[ $route ] );
		}

		return $endpoints;
	}

	/**
	 * No users sitemap.
	 *
	 * @param mixed  $provider Sitemap provider.
	 * @param string $name     Provider name.
	 * @return mixed
	 */
	public static function filter_sitemap_provider( $provider, $name ) {
		return 'users' === $name ? false : $provider;
	}

	/**
	 * oEmbed without the author's name and profile address.
	 *
	 * @param array<string, mixed> $data Response data.
	 * @return array<string, mixed>
	 */
	public static function filter_oembed( $data ) {
		if ( is_array( $data ) ) {
			unset( $data['author_name'], $data['author_url'] );
		}

		return $data;
	}

	/**
	 * `?author=N` and author archives answer 404 instead of naming the login.
	 */
	public static function block_author_scan(): void {
		if ( current_user_can( 'list_users' ) ) {
			return;
		}

		// phpcs:ignore WordPress.Security.NonceVerification.Recommended -- read-only probe.
		$probing = isset( $_GET['author'] );

		if ( ! $probing && ! is_author() ) {
			return;
		}

		global $wp_query;
		if ( is_object( $wp_query ) && method_exists( $wp_query, 'set_404' ) ) {
			$wp_query->set_404();
		}
		status_header( 404 );
		nocache_headers();
	}
}
