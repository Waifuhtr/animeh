<?php
/**
 * A client for jikan-edge — MyAnimeList data without a key.
 *
 * https://github.com/LucasHenriqueDiniz/jikan-edge. The default address is
 * the author's public deployment; the project is MIT and runs on Cloudflare
 * Workers, so a site that outgrows the shared one can deploy its own and put
 * that address in the settings.
 *
 * Answers are cached for a day. Metadata about a series changes slowly, and
 * the upstream asks callers to be gentle with it.
 *
 * @package Animeh
 */

declare( strict_types = 1 );

namespace Animeh\Storage;

use WP_Error;

/**
 * Thin, cached HTTP client.
 */
final class JikanClient {

	/**
	 * Where the settings live.
	 */
	private const OPTION = 'animeh_jikan';

	/**
	 * The public deployment.
	 */
	public const DEFAULT_BASE = 'https://jikan.lucashdo.com';

	/**
	 * How long an answer is kept.
	 */
	private const TTL = DAY_IN_SECONDS;

	/**
	 * Settings with defaults filled in.
	 *
	 * @return array{enabled: bool, base_url: string}
	 */
	public static function settings(): array {
		$stored = get_option( self::OPTION, array() );
		$stored = is_array( $stored ) ? $stored : array();

		$base = trim( (string) ( $stored['base_url'] ?? '' ) );

		return array(
			// On by default: it needs no key, so there is nothing to set up.
			'enabled'  => ! array_key_exists( 'enabled', $stored ) || (bool) $stored['enabled'],
			'base_url' => '' === $base ? self::DEFAULT_BASE : rtrim( $base, '/' ),
		);
	}

	/**
	 * Save the settings.
	 *
	 * @param array<string, mixed> $data `enabled`, `base_url`.
	 * @return array{enabled: bool, base_url: string}
	 */
	public static function save_settings( array $data ): array {
		$current = self::settings();

		if ( array_key_exists( 'enabled', $data ) ) {
			$current['enabled'] = (bool) $data['enabled'];
		}

		if ( array_key_exists( 'base_url', $data ) ) {
			$base = rtrim( trim( (string) $data['base_url'] ), '/' );
			// Only https: this is fetched by the server, and a plain-http
			// address would let anything on the path rewrite the catalogue.
			$current['base_url'] = '' === $base || ! str_starts_with( $base, 'https://' ) ? self::DEFAULT_BASE : $base;
		}

		update_option( self::OPTION, $current, false );

		return $current;
	}

	/**
	 * Search anime, manga or novels.
	 *
	 * @param string $query Text.
	 * @param string $kind  `anime`, `manga` or `novel`.
	 * @param int    $page  Page.
	 * @return array{items: array<int, array<string, mixed>>, has_next: bool}|WP_Error
	 */
	public function search( string $query, string $kind, int $page = 1 ) {
		$result = $this->search_page( $query, $kind, $page );

		// Past the last page the upstream answers 404 rather than an empty
		// list. That is the end of the results, not an error to show.
		if ( $result instanceof WP_Error && $page > 1 && 404 === (int) ( $result->get_error_data()['status'] ?? 0 ) ) {
			return array( 'items' => array(), 'has_next' => false );
		}

		return $result;
	}

	/**
	 * One page of {@see self::search()}, errors as they came.
	 *
	 * @param string $query Text.
	 * @param string $kind  Shelf.
	 * @param int    $page  Page.
	 * @return array{items: array<int, array<string, mixed>>, has_next: bool}|WP_Error
	 */
	private function search_page( string $query, string $kind, int $page ) {
		$page = max( 1, min( 1000, $page ) );
		$base = array( 'page' => $page );

		if ( '' !== trim( $query ) ) {
			// The upstream refuses anything over 64 characters.
			$base['q'] = mb_substr( trim( $query ), 0, 64 );
		}

		if ( 'anime' === $kind ) {
			$answer = $this->get( '/v1/anime', $base );
			return $this->hits( $answer, 'anime' );
		}

		if ( 'novel' === $kind ) {
			// One request. jikan-edge answers `type=novel` with exactly the
			// `type=lightnovel` list, so asking both and merging put every
			// title in the result twice — and the app's list, keyed by id,
			// crashed on the duplicate.
			$hits = $this->hits( $this->get( '/v1/manga', $base + array( 'type' => 'lightnovel' ) ), 'manga' );
			if ( $hits instanceof WP_Error ) {
				return $hits;
			}

			// And only novels, should the filter ever let manga through.
			$hits['items'] = array_values(
				array_filter( $hits['items'], static fn ( array $item ): bool => 'novel' === $item['kind'] )
			);

			return $hits;
		}

		return $this->hits( $this->get( '/v1/manga', $base ), 'manga' );
	}

	/**
	 * One entry in full.
	 *
	 * @param int    $mal_id   MyAnimeList id.
	 * @param string $endpoint `anime` or `manga` (novels are under manga).
	 * @return array<string, mixed>|WP_Error The `data` object.
	 */
	public function entry( int $mal_id, string $endpoint ) {
		$answer = $this->get( '/v1/' . ( 'anime' === $endpoint ? 'anime' : 'manga' ) . '/' . $mal_id, array() );

		if ( $answer instanceof WP_Error ) {
			return $answer;
		}

		if ( ! is_array( $answer['data'] ?? null ) ) {
			return new WP_Error( 'JIKAN_ERROR', __( 'Jikan bu kayıt için veri döndürmedi.', 'animeh' ), array( 'status' => 404 ) );
		}

		return $answer['data'];
	}

	/**
	 * GET, through the cache.
	 *
	 * @param string               $path  Path under the base.
	 * @param array<string, mixed> $query Query.
	 * @return array<string, mixed>|WP_Error
	 */
	private function get( string $path, array $query ) {
		$settings = self::settings();

		if ( ! $settings['enabled'] ) {
			return new WP_Error( 'JIKAN_ERROR', __( 'Jikan entegrasyonu kapalı.', 'animeh' ), array( 'status' => 503 ) );
		}

		$url = $settings['base_url'] . $path . ( array() === $query ? '' : '?' . http_build_query( $query ) );
		$key = 'animeh_jikan_' . md5( $url );

		$cached = get_transient( $key );
		if ( is_array( $cached ) ) {
			return $cached;
		}

		$response = wp_remote_get(
			$url,
			array(
				'timeout'     => 20,
				'redirection' => 2,
				'headers'     => array( 'Accept' => 'application/json' ),
			)
		);

		if ( is_wp_error( $response ) ) {
			( new LogRepository() )->error( 'JIKAN_ERROR', $response->get_error_message(), array( 'url' => $url ) );

			return new WP_Error( 'JIKAN_ERROR', __( 'Jikan sunucusuna ulaşılamadı.', 'animeh' ), array( 'status' => 502 ) );
		}

		$status  = (int) wp_remote_retrieve_response_code( $response );
		$decoded = json_decode( (string) wp_remote_retrieve_body( $response ), true );

		if ( 200 !== $status || ! is_array( $decoded ) ) {
			$message = is_array( $decoded ) ? (string) ( $decoded['error']['message'] ?? '' ) : '';

			return new WP_Error(
				'JIKAN_ERROR',
				'' !== $message
					? $message
					: sprintf(
						/* translators: %d: HTTP status. */
						__( 'Jikan %d yanıtı döndü.', 'animeh' ),
						$status
					),
				array( 'status' => 404 === $status ? 404 : 502 )
			);
		}

		set_transient( $key, $decoded, self::TTL );

		return $decoded;
	}

	/**
	 * A search answer as the panel's list.
	 *
	 * @param array<string, mixed>|WP_Error $answer   Decoded answer.
	 * @param string                        $endpoint `anime` or `manga`.
	 * @return array{items: array<int, array<string, mixed>>, has_next: bool}|WP_Error
	 */
	private function hits( $answer, string $endpoint ) {
		if ( $answer instanceof WP_Error ) {
			return $answer;
		}

		$items = array();
		foreach ( (array) ( $answer['data'] ?? array() ) as $item ) {
			if ( ! is_array( $item ) ) {
				continue;
			}
			$hit = \Animeh\Support\JikanMapper::hit( $item, $endpoint );
			if ( $hit['mal_id'] > 0 ) {
				$items[ $hit['mal_id'] ] ??= $hit;
			}
		}
		$items = array_values( $items );

		return array(
			'items'    => $items,
			'has_next' => (bool) ( $answer['meta']['pagination']['hasNextPage'] ?? false ),
		);
	}
}
