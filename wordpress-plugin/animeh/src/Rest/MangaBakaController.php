<?php
/**
 * Manga and novel details from MangaBaka.
 *
 * Three things: search, import (create or refresh a work), and `entry` —
 * the mapped fields of one series without saving anything, which is what
 * the edit form's "Bilgileri doldur" uses to fill a work that already
 * exists.
 *
 * @package Animeh
 */

declare( strict_types = 1 );

namespace Animeh\Rest;

use Animeh\Storage\CatalogRepository;
use Animeh\Storage\CatalogSchema;
use Animeh\Storage\LogRepository;
use Animeh\Storage\MangaBakaClient;
use Animeh\Support\MangaBakaMapper;
use WP_Error;
use WP_REST_Request;
use WP_REST_Response;
use WP_REST_Server;

/**
 * The MangaBaka endpoints.
 */
final class MangaBakaController {

	/**
	 * Register the routes.
	 */
	public function register_routes(): void {
		$namespace = FontsController::NAMESPACE;
		$moderate  = array( Permissions::class, 'require_moderate' );
		$kinds     = array( CatalogSchema::KIND_MANGA, CatalogSchema::KIND_NOVEL );

		register_rest_route(
			$namespace,
			'/admin/mangabaka/search',
			array(
				'methods'             => WP_REST_Server::READABLE,
				'callback'            => array( $this, 'search' ),
				'permission_callback' => $moderate,
				'args'                => array(
					'q'    => array( 'type' => 'string', 'default' => '', 'sanitize_callback' => 'sanitize_text_field' ),
					'kind' => array( 'type' => 'string', 'default' => CatalogSchema::KIND_MANGA, 'enum' => $kinds ),
					'page' => array( 'type' => 'integer', 'default' => 1, 'sanitize_callback' => 'absint' ),
				),
			)
		);

		register_rest_route(
			$namespace,
			'/admin/mangabaka/import',
			array(
				'methods'             => WP_REST_Server::CREATABLE,
				'callback'            => array( $this, 'import' ),
				'permission_callback' => $moderate,
				'args'                => array(
					'id'      => array( 'type' => 'integer', 'required' => true, 'sanitize_callback' => 'absint' ),
					'publish' => array( 'type' => 'boolean', 'default' => false ),
				),
			)
		);

		register_rest_route(
			$namespace,
			'/admin/mangabaka/entry',
			array(
				'methods'             => WP_REST_Server::READABLE,
				'callback'            => array( $this, 'entry' ),
				'permission_callback' => $moderate,
				'args'                => array(
					'id' => array( 'type' => 'integer', 'required' => true, 'sanitize_callback' => 'absint' ),
				),
			)
		);
	}

	/**
	 * Search one shelf.
	 *
	 * @param WP_REST_Request $request Request.
	 * @return WP_REST_Response|WP_Error
	 */
	public function search( WP_REST_Request $request ) {
		$page   = max( 1, (int) $request->get_param( 'page' ) );
		$result = ( new MangaBakaClient() )->search(
			(string) $request->get_param( 'q' ),
			(string) $request->get_param( 'kind' ),
			$page
		);

		if ( $result instanceof WP_Error ) {
			return $result;
		}

		$repo  = new CatalogRepository();
		$items = array();

		foreach ( $result['items'] as $hit ) {
			// Told whether it is already here, so the panel can say
			// "update" rather than offer a second copy.
			$existing       = $repo->work_by_mangabaka_id( (int) $hit['id'] );
			$hit['work_id'] = null === $existing ? 0 : (int) $existing['id'];
			$items[]        = $hit;
		}

		return new WP_REST_Response(
			array(
				'items'    => $items,
				'has_next' => $result['has_next'],
				'page'     => $page,
			)
		);
	}

	/**
	 * The mapped fields of one series, nothing saved.
	 *
	 * @param WP_REST_Request $request Request.
	 * @return WP_REST_Response|WP_Error
	 */
	public function entry( WP_REST_Request $request ) {
		$series = ( new MangaBakaClient() )->series( (int) $request->get_param( 'id' ) );
		if ( $series instanceof WP_Error ) {
			return $series;
		}

		return new WP_REST_Response( array( 'fields' => MangaBakaMapper::work( $series ) ) );
	}

	/**
	 * Create or refresh a work from one series.
	 *
	 * @param WP_REST_Request $request Request.
	 * @return WP_REST_Response|WP_Error
	 */
	public function import( WP_REST_Request $request ) {
		$series = ( new MangaBakaClient() )->series( (int) $request->get_param( 'id' ) );
		if ( $series instanceof WP_Error ) {
			return $series;
		}

		$mapped = MangaBakaMapper::work( $series );
		$repo   = new CatalogRepository();

		// The same series, if it is already here: by its MangaBaka id, or by
		// its MyAnimeList id when it came from the Jikan import first.
		$existing = $repo->work_by_mangabaka_id( (int) $mapped['mangabaka_id'] )
			?? $repo->work_by_mal_id( (int) $mapped['mal_id'], (string) $mapped['kind'] );

		$work_id = null === $existing ? 0 : (int) $existing['id'];
		$row     = self::row( $mapped );

		if ( null !== $existing ) {
			// What somebody set here stays: the address, whether it is
			// public, a poster that did not come from a metadata source, and
			// the adult flag once it is on.
			$row['slug']      = (string) $existing['slug'];
			$row['published'] = (int) $existing['published'];
			$row['adult']     = ( $mapped['adult'] || (int) $existing['adult'] ) ? 1 : 0;

			$poster = (string) $existing['poster_url'];
			if ( '' !== $poster && ! self::is_source_image( $poster ) ) {
				unset( $row['poster_url'] );
			}
		} else {
			$row['published']  = $request->get_param( 'publish' ) ? 1 : 0;
			$row['adult']      = $mapped['adult'] ? 1 : 0;
			$row['created_by'] = get_current_user_id();
		}

		$saved = $repo->save_work( $row, $work_id );
		if ( $saved instanceof WP_Error ) {
			return $saved;
		}

		$work = $repo->work( (int) $saved );

		// The cover into our own bucket, when the site copies artwork.
		if ( null !== $work ) {
			$work = ( new AdminController() )->optimise_artwork( $repo, $work );
		}

		( new LogRepository() )->record(
			'info',
			'MANGABAKA_IMPORT',
			'MangaBaka içe aktarma',
			array( 'mangabaka_id' => $mapped['mangabaka_id'], 'kind' => $mapped['kind'], 'work_id' => $saved ),
			get_current_user_id()
		);

		return new WP_REST_Response(
			array(
				'created' => 0 === $work_id,
				'work'    => null !== $work ? CatalogController::work_payload( $work ) : null,
			),
			0 === $work_id ? 201 : 200
		);
	}

	/**
	 * Mapped fields as a works row.
	 *
	 * @param array<string, mixed> $mapped From MangaBakaMapper::work().
	 * @return array<string, mixed>
	 */
	private static function row( array $mapped ): array {
		$row = $mapped;

		$row['genres']   = (string) wp_json_encode( $mapped['genres'] );
		$row['synonyms'] = (string) wp_json_encode( $mapped['synonyms'] );
		unset( $row['adult'] );

		// A MyAnimeList id of zero is "not known", not "none": it must not
		// clear one an earlier Jikan import stored.
		if ( 0 === (int) $row['mal_id'] ) {
			unset( $row['mal_id'] );
		}

		return $row;
	}

	/**
	 * Whether a poster address is one a metadata source handed out, and so
	 * fair to replace on a refresh.
	 *
	 * @param string $url Address.
	 */
	public static function is_source_image( string $url ): bool {
		foreach ( array( 'mangabaka.dev', 'myanimelist.net', 'tmdb.org', 'anilist.co' ) as $host ) {
			if ( str_contains( $url, $host ) ) {
				return true;
			}
		}

		return false;
	}
}
