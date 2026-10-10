<?php
/**
 * A client for the MangaBaka API — manga and novel details without a key.
 *
 * https://mangabaka.org/api. Public, no authentication, 180 requests a
 * minute per address, and answers are cached here for a day on top of
 * MangaBaka's own cache. Search asks for every content rating explicitly:
 * the catalogue carries adult titles too, and their details are needed as
 * much as anyone else's.
 *
 * @package Animeh
 */

declare( strict_types = 1 );

namespace Animeh\Storage;

use Animeh\Support\MangaBakaMapper;
use WP_Error;

/**
 * Thin, cached HTTP client.
 */
final class MangaBakaClient {

	/**
	 * Where the API answers.
	 */
	public const BASE = 'https://api.mangabaka.org';

	/**
	 * Settings option.
	 */
	private const OPTION = 'animeh_mangabaka';

	/**
	 * How long an answer is kept.
	 */
	private const TTL = DAY_IN_SECONDS;

	/**
	 * Every content rating, asked for by name.
	 */
	private const RATINGS = array( 'safe', 'suggestive', 'erotica', 'pornographic' );

	/**
	 * Settings, with defaults.
	 *
	 * @return array{enabled: bool}
	 */
	public static function settings(): array {
		$stored = get_option( self::OPTION, array() );
		$stored = is_array( $stored ) ? $stored : array();

		return array(
			// On by default: no key, nothing to set up.
			'enabled' => ! array_key_exists( 'enabled', $stored ) || (bool) $stored['enabled'],
		);
	}

	/**
	 * Save the settings.
	 *
	 * @param array<string, mixed> $data `enabled`.
	 * @return array{enabled: bool}
	 */
	public static function save_settings( array $data ): array {
		$current = self::settings();

		if ( array_key_exists( 'enabled', $data ) ) {
			$current['enabled'] = (bool) $data['enabled'];
		}

		update_option( self::OPTION, $current, false );

		return $current;
	}

	/**
	 * Search the manga or the novel shelf.
	 *
	 * @param string $query Text.
	 * @param string $kind  `manga` or `novel`.
	 * @param int    $page  Page, from 1.
	 * @return array{items: array<int, array<string, mixed>>, has_next: bool}|WP_Error
	 */
	public function search( string $query, string $kind, int $page = 1 ) {
		$params = array(
			array( 'page', (string) max( 1, min( 100, $page ) ) ),
			array( 'limit', '25' ),
		);

		if ( '' !== trim( $query ) ) {
			$params[] = array( 'q', mb_substr( trim( $query ), 0, 200 ) );
		} else {
			$params[] = array( 'sort_by', 'popularity_desc' );
		}

		$types = 'novel' === $kind ? array( 'novel' ) : MangaBakaMapper::MANGA_TYPES;
		foreach ( $types as $type ) {
			$params[] = array( 'type', $type );
		}
		foreach ( self::RATINGS as $rating ) {
			$params[] = array( 'content_rating', $rating );
		}

		$answer = $this->get( '/v1/series/search', $params );
		if ( $answer instanceof WP_Error ) {
			return $answer;
		}

		$items = array();
		foreach ( (array) ( $answer['data'] ?? array() ) as $series ) {
			if ( is_array( $series ) && ! empty( $series['id'] ) ) {
				$items[ (int) $series['id'] ] ??= MangaBakaMapper::hit( $series );
			}
		}

		return array(
			'items'    => array_values( $items ),
			'has_next' => ! empty( $answer['pagination']['next'] ),
		);
	}

	/**
	 * One series in full.
	 *
	 * A series that was merged into another answers with the one it was
	 * merged into, so an old id still lands on the right record.
	 *
	 * @param int $id MangaBaka series id.
	 * @return array<string, mixed>|WP_Error The series object.
	 */
	public function series( int $id ) {
		$answer = $this->get( '/v1/series/' . $id, array() );
		if ( $answer instanceof WP_Error ) {
			return $answer;
		}

		$series = $answer['data'] ?? null;
		if ( ! is_array( $series ) ) {
			return new WP_Error( 'MANGABAKA_ERROR', __( 'MangaBaka bu seri için veri döndürmedi.', 'animeh' ), array( 'status' => 404 ) );
		}

		$merged = (int) ( $series['merged_with'] ?? 0 );
		if ( $merged > 0 && $merged !== $id ) {
			return $this->series( $merged );
		}

		return $series;
	}

	/**
	 * GET, through the cache.
	 *
	 * Query parameters are a list of pairs because MangaBaka repeats a key
	 * for a list (`type=manga&type=manhwa`), which http_build_query cannot
	 * write.
	 *
	 * @param string                    $path   Path.
	 * @param array<int, array{0: string, 1: string}> $params Query pairs.
	 * @return array<string, mixed>|WP_Error
	 */
	private function get( string $path, array $params ) {
		if ( ! self::settings()['enabled'] ) {
			return new WP_Error( 'MANGABAKA_ERROR', __( 'MangaBaka entegrasyonu kapalı.', 'animeh' ), array( 'status' => 503 ) );
		}

		$query = implode( '&', array_map( static fn ( array $pair ): string => rawurlencode( $pair[0] ) . '=' . rawurlencode( $pair[1] ), $params ) );
		$url   = self::BASE . $path . ( '' === $query ? '' : '?' . $query );
		$key   = 'animeh_mangabaka_' . md5( $url );

		$cached = get_transient( $key );
		if ( is_array( $cached ) ) {
			return $cached;
		}

		$response = wp_remote_get(
			$url,
			array(
				'timeout'     => 20,
				'redirection' => 2,
				'headers'     => array(
					'Accept'     => 'application/json',
					// Named, as their API page asks of anything automated.
					'User-Agent' => 'Animeh/' . \Animeh\VERSION . ' (+' . home_url( '/' ) . ')',
				),
			)
		);

		if ( is_wp_error( $response ) ) {
			( new LogRepository() )->error( 'MANGABAKA_ERROR', $response->get_error_message(), array( 'url' => $url ) );

			return new WP_Error( 'MANGABAKA_ERROR', __( 'MangaBaka sunucusuna ulaşılamadı.', 'animeh' ), array( 'status' => 502 ) );
		}

		$status  = (int) wp_remote_retrieve_response_code( $response );
		$decoded = json_decode( (string) wp_remote_retrieve_body( $response ), true );

		if ( 200 !== $status || ! is_array( $decoded ) ) {
			$message = is_array( $decoded ) ? (string) ( $decoded['message'] ?? '' ) : '';

			if ( 429 === $status ) {
				$message = __( 'MangaBaka istek sınırına ulaşıldı, bir dakika sonra tekrar dene.', 'animeh' );
			}

			return new WP_Error(
				'MANGABAKA_ERROR',
				'' !== $message
					? $message
					: sprintf(
						/* translators: %d: HTTP status. */
						__( 'MangaBaka %d yanıtı döndü.', 'animeh' ),
						$status
					),
				array( 'status' => in_array( $status, array( 404, 429 ), true ) ? $status : 502 )
			);
		}

		set_transient( $key, $decoded, self::TTL );

		return $decoded;
	}
}
