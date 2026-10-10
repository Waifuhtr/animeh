<?php
/**
 * Importing from MyAnimeList, through jikan-edge.
 *
 * The third metadata source, after Tenrai and TMDB, and the only one with
 * novels in it. Search and import, for all three shelves; the settings are
 * one address, because the service needs no key.
 *
 * @package Animeh
 */

declare( strict_types = 1 );

namespace Animeh\Rest;

use Animeh\Storage\CatalogRepository;
use Animeh\Storage\CatalogSchema;
use Animeh\Storage\JikanClient;
use Animeh\Storage\LogRepository;
use Animeh\Support\JikanMapper;
use WP_Error;
use WP_REST_Request;
use WP_REST_Response;
use WP_REST_Server;

/**
 * The Jikan endpoints.
 */
final class JikanController {

	/**
	 * Register the routes.
	 */
	public function register_routes(): void {
		$namespace = FontsController::NAMESPACE;
		$moderate  = array( Permissions::class, 'require_moderate' );
		$manage    = array( Permissions::class, 'require_manage' );
		$kinds     = array( CatalogSchema::KIND_ANIME, CatalogSchema::KIND_MANGA, CatalogSchema::KIND_NOVEL );

		register_rest_route(
			$namespace,
			'/admin/jikan/search',
			array(
				'methods'             => WP_REST_Server::READABLE,
				'callback'            => array( $this, 'search' ),
				'permission_callback' => $moderate,
				'args'                => array(
					'q'    => array( 'type' => 'string', 'default' => '', 'sanitize_callback' => 'sanitize_text_field' ),
					'kind' => array( 'type' => 'string', 'default' => CatalogSchema::KIND_ANIME, 'enum' => $kinds ),
					'page' => array( 'type' => 'integer', 'default' => 1, 'sanitize_callback' => 'absint' ),
				),
			)
		);

		register_rest_route(
			$namespace,
			'/admin/jikan/import',
			array(
				'methods'             => WP_REST_Server::CREATABLE,
				'callback'            => array( $this, 'import' ),
				'permission_callback' => $moderate,
				'args'                => array(
					'mal_id'  => array( 'type' => 'integer', 'required' => true, 'sanitize_callback' => 'absint' ),
					// Which collection the id is from: anime and manga are
					// numbered separately. Novels are under manga.
					'kind'    => array( 'type' => 'string', 'default' => CatalogSchema::KIND_ANIME, 'enum' => $kinds ),
					'publish' => array( 'type' => 'boolean', 'default' => false ),
				),
			)
		);

		// The mapped fields of one entry, nothing saved: what the edit
		// form's "Bilgileri doldur" fills an existing work with.
		register_rest_route(
			$namespace,
			'/admin/jikan/entry',
			array(
				'methods'             => WP_REST_Server::READABLE,
				'callback'            => array( $this, 'entry' ),
				'permission_callback' => $moderate,
				'args'                => array(
					'mal_id' => array( 'type' => 'integer', 'required' => true, 'sanitize_callback' => 'absint' ),
					'kind'   => array( 'type' => 'string', 'default' => CatalogSchema::KIND_ANIME, 'enum' => $kinds ),
				),
			)
		);

		register_rest_route(
			$namespace,
			'/admin/jikan/settings',
			array(
				array(
					'methods'             => WP_REST_Server::READABLE,
					'callback'            => array( $this, 'settings' ),
					'permission_callback' => $manage,
				),
				array(
					'methods'             => WP_REST_Server::CREATABLE,
					'callback'            => array( $this, 'save_settings' ),
					'permission_callback' => $manage,
					'args'                => array(
						'enabled'  => array( 'type' => 'boolean' ),
						'base_url' => array( 'type' => 'string', 'sanitize_callback' => 'esc_url_raw' ),
					),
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
		$kind   = (string) $request->get_param( 'kind' );
		$result = ( new JikanClient() )->search(
			(string) $request->get_param( 'q' ),
			$kind,
			(int) $request->get_param( 'page' )
		);

		if ( $result instanceof WP_Error ) {
			return $result;
		}

		$repo  = new CatalogRepository();
		$items = array();

		foreach ( $result['items'] as $hit ) {
			// Told whether it is already here, so the panel can say "update"
			// rather than offer to add a second copy.
			$existing         = $repo->work_by_mal_id( (int) $hit['mal_id'], (string) $hit['kind'] );
			$hit['work_id']   = null === $existing ? 0 : (int) $existing['id'];
			$items[]          = $hit;
		}

		return new WP_REST_Response(
			array(
				'items'    => $items,
				'has_next' => $result['has_next'],
				'page'     => max( 1, (int) $request->get_param( 'page' ) ),
			)
		);
	}

	/**
	 * The mapped fields of one entry, without saving.
	 *
	 * @param WP_REST_Request $request Request.
	 * @return WP_REST_Response|WP_Error
	 */
	public function entry( WP_REST_Request $request ) {
		$endpoint = CatalogSchema::KIND_ANIME === (string) $request->get_param( 'kind' ) ? 'anime' : 'manga';
		$data     = ( new JikanClient() )->entry( (int) $request->get_param( 'mal_id' ), $endpoint );

		if ( $data instanceof WP_Error ) {
			return $data;
		}

		return new WP_REST_Response( array( 'fields' => JikanMapper::work( $data, $endpoint ) ) );
	}

	/**
	 * Create or refresh a work from one entry.
	 *
	 * @param WP_REST_Request $request Request.
	 * @return WP_REST_Response|WP_Error
	 */
	public function import( WP_REST_Request $request ) {
		$mal_id   = (int) $request->get_param( 'mal_id' );
		$endpoint = CatalogSchema::KIND_ANIME === (string) $request->get_param( 'kind' ) ? 'anime' : 'manga';

		$data = ( new JikanClient() )->entry( $mal_id, $endpoint );
		if ( $data instanceof WP_Error ) {
			return $data;
		}

		$mapped = JikanMapper::work( $data, $endpoint );
		$repo   = new CatalogRepository();

		$existing = $repo->work_by_mal_id( $mal_id, (string) $mapped['kind'] );
		$work_id  = null === $existing ? 0 : (int) $existing['id'];

		$row = array(
			'kind'             => $mapped['kind'],
			'mal_id'           => $mal_id,
			'title'            => $mapped['title'],
			'title_english'    => $mapped['title_english'],
			'title_japanese'   => $mapped['title_japanese'],
			'synonyms'         => wp_json_encode( $mapped['synonyms'] ),
			'synopsis'         => $mapped['synopsis'],
			'poster_url'       => $mapped['poster_url'],
			'trailer_url'      => $mapped['trailer_url'],
			'score'            => $mapped['score'],
			'popularity'       => $mapped['popularity'],
			'year'             => $mapped['year'],
			'season'           => $mapped['season'],
			'status'           => $mapped['status'],
			'format'           => $mapped['format'],
			'rating'           => $mapped['rating'],
			'studio'           => $mapped['studio'],
			'author'           => $mapped['author'],
			'genres'           => wp_json_encode( $mapped['genres'] ),
			'total_episodes'   => $mapped['total_episodes'],
			'duration_seconds' => $mapped['duration_seconds'],
		);

		if ( null !== $existing ) {
			// What somebody set by hand here is kept: the address, whether
			// it is public, the artwork if it was replaced, and the adult flag
			// once anyone has turned it on.
			$row['slug']      = (string) $existing['slug'];
			$row['published'] = (int) $existing['published'];
			$row['adult']     = ( $mapped['adult'] || (int) $existing['adult'] ) ? 1 : 0;

			// A poster that did not come from MyAnimeList was put there on
			// purpose — uploaded to the bucket, or taken from TMDB.
			$poster = (string) $existing['poster_url'];
			if ( '' !== $poster && ! str_contains( $poster, 'myanimelist.net' ) ) {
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

		( new LogRepository() )->record(
			'info',
			'JIKAN_IMPORT',
			'Jikan içe aktarma',
			array( 'mal_id' => $mal_id, 'kind' => $mapped['kind'], 'work_id' => $saved ),
			get_current_user_id()
		);

		$work = $repo->work( (int) $saved );

		// The cover into our own bucket, when the site copies artwork.
		if ( null !== $work ) {
			$work = ( new AdminController() )->optimise_artwork( $repo, $work );
		}

		return new WP_REST_Response(
			array(
				'created' => 0 === $work_id,
				'work'    => null !== $work ? CatalogController::work_payload( $work ) : null,
			),
			0 === $work_id ? 201 : 200
		);
	}

	/**
	 * The settings.
	 */
	public function settings(): WP_REST_Response {
		return new WP_REST_Response( JikanClient::settings() + array( 'default_base_url' => JikanClient::DEFAULT_BASE ) );
	}

	/**
	 * Save the settings.
	 *
	 * @param WP_REST_Request $request Request.
	 */
	public function save_settings( WP_REST_Request $request ): WP_REST_Response {
		$data = array();

		foreach ( array( 'enabled', 'base_url' ) as $key ) {
			if ( null !== $request->get_param( $key ) ) {
				$data[ $key ] = $request->get_param( $key );
			}
		}

		return new WP_REST_Response( JikanClient::save_settings( $data ) + array( 'default_base_url' => JikanClient::DEFAULT_BASE ) );
	}
}
