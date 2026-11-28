<?php
/**
 * AnimehTok Phase C REST endpoints: watch events (C1), viewer feed controls (C2),
 * and watch history (C3).
 *
 * @package Animeh
 */

declare( strict_types = 1 );

namespace Animeh\Rest;

use Animeh\Storage\ShortsFeedRanker;
use Animeh\Storage\ShortsRepository;
use Animeh\Support\FeedScore;
use WP_Error;
use WP_REST_Request;
use WP_REST_Response;
use WP_REST_Server;

/**
 * REST controller for watch events, not-interested, keyword filters, feed reset, and watch history.
 */
final class ShortsFeedController {

	/** @var ShortsRepository */
	private ShortsRepository $shorts;

	/** @var ShortsFeedRanker */
	private ShortsFeedRanker $ranker;

	/**
	 * Constructor.
	 *
	 * @param ShortsFeedRanker|null $ranker Feed ranker & storage.
	 * @param ShortsRepository|null $shorts Core shorts repository.
	 */
	public function __construct(
		?ShortsFeedRanker $ranker = null,
		?ShortsRepository $shorts = null
	) {
		$this->shorts = $shorts ?? new ShortsRepository();
		$this->ranker = $ranker ?? new ShortsFeedRanker( $this->shorts );
	}

	/**
	 * Register Phase C routes.
	 */
	public function register_routes(): void {
		$namespace = FontsController::NAMESPACE;
		$guard     = array( AuthController::class, 'require_login' );

		// C1: Watch events batch (<= 50). Signed-out callers get a lightweight view_count bump.
		register_rest_route(
			$namespace,
			'/shorts/events',
			array(
				'methods'             => WP_REST_Server::CREATABLE,
				'callback'            => array( $this, 'events' ),
				'permission_callback' => '__return_true',
				'args'                => array(
					'events' => array(
						'required' => true,
						'type'     => 'array',
					),
				),
			)
		);

		// C2: Mark a video as Not Interested.
		register_rest_route(
			$namespace,
			'/shorts/(?P<id>\d+)/not-interested',
			array(
				'methods'             => WP_REST_Server::CREATABLE,
				'callback'            => array( $this, 'not_interested' ),
				'permission_callback' => $guard,
				'args'                => array(
					'id' => array(
						'required'          => true,
						'type'              => 'integer',
						'sanitize_callback' => 'absint',
					),
				),
			)
		);

		// C2: Keyword filters list / create / delete (?id= or ?keyword=).
		register_rest_route(
			$namespace,
			'/me/shorts/keyword-filters',
			array(
				array(
					'methods'             => WP_REST_Server::READABLE,
					'callback'            => array( $this, 'list_keyword_filters' ),
					'permission_callback' => $guard,
				),
				array(
					'methods'             => WP_REST_Server::CREATABLE,
					'callback'            => array( $this, 'add_keyword_filter' ),
					'permission_callback' => $guard,
					'args'                => array(
						'keyword' => array(
							'required'          => true,
							'type'              => 'string',
							'sanitize_callback' => 'sanitize_text_field',
						),
					),
				),
				array(
					'methods'             => WP_REST_Server::DELETABLE,
					'callback'            => array( $this, 'delete_keyword_filter' ),
					'permission_callback' => $guard,
					'args'                => array(
						'id'      => array(
							'type'              => 'integer',
							'sanitize_callback' => 'absint',
						),
						'keyword' => array(
							'type'              => 'string',
							'sanitize_callback' => 'sanitize_text_field',
						),
					),
				),
			)
		);

		// C2: Reset personalised feed signals.
		register_rest_route(
			$namespace,
			'/me/shorts/feed/reset',
			array(
				'methods'             => WP_REST_Server::CREATABLE,
				'callback'            => array( $this, 'reset_feed' ),
				'permission_callback' => $guard,
			)
		);

		// C3: Watch history list & clear.
		register_rest_route(
			$namespace,
			'/me/shorts/history',
			array(
				array(
					'methods'             => WP_REST_Server::READABLE,
					'callback'            => array( $this, 'history' ),
					'permission_callback' => $guard,
					'args'                => array(
						'offset'   => array(
							'type'              => 'integer',
							'default'           => 0,
							'sanitize_callback' => 'absint',
						),
						'per_page' => array(
							'type'              => 'integer',
							'default'           => 21,
							'sanitize_callback' => 'absint',
						),
					),
				),
				array(
					'methods'             => WP_REST_Server::DELETABLE,
					'callback'            => array( $this, 'clear_history' ),
					'permission_callback' => $guard,
				),
			)
		);
	}

	/* ── C1: Watch events ────────────────────────────────────────────── */

	/**
	 * POST /shorts/events
	 *
	 * @param WP_REST_Request $request Request.
	 * @return WP_REST_Response|WP_Error
	 */
	public function events( WP_REST_Request $request ) {
		$raw_events = $request->get_param( 'events' );

		if ( ! is_array( $raw_events ) ) {
			return new WP_Error(
				'BAD_EVENTS',
				__( 'Geçersiz olay listesi.', 'animeh' ),
				array( 'status' => 400 )
			);
		}

		if ( count( $raw_events ) > FeedScore::MAX_EVENTS_PER_BATCH ) {
			return new WP_Error(
				'TOO_MANY_EVENTS',
				__( 'Tek istekte en fazla 50 izleme olayı gönderilebilir.', 'animeh' ),
				array( 'status' => 400 )
			);
		}

		$viewer   = get_current_user_id();
		$accepted = $this->ranker->record_events( $viewer, $raw_events );

		return new WP_REST_Response(
			array(
				'ok'       => true,
				'accepted' => $accepted,
			)
		);
	}

	/* ── C2: Not Interested, Keyword Filters, Feed Reset ─────────────── */

	/**
	 * POST /shorts/{id}/not-interested
	 *
	 * @param WP_REST_Request $request Request.
	 * @return WP_REST_Response|WP_Error
	 */
	public function not_interested( WP_REST_Request $request ) {
		$viewer   = get_current_user_id();
		$short_id = (int) $request->get_param( 'id' );
		$short    = $this->shorts->find( $short_id, $viewer );

		if ( null === $short || empty( $short['published'] ) ) {
			return new WP_Error(
				'NOT_FOUND',
				__( 'Video bulunamadı.', 'animeh' ),
				array( 'status' => 404 )
			);
		}

		$this->ranker->mark_not_interested( $viewer, $short_id );

		return new WP_REST_Response( array( 'ok' => true ) );
	}

	/**
	 * GET /me/shorts/keyword-filters
	 */
	public function list_keyword_filters(): WP_REST_Response {
		$viewer = get_current_user_id();
		$rows   = $this->ranker->keyword_filters( $viewer );
		$items  = array_map( array( $this, 'keyword_payload' ), $rows );

		return new WP_REST_Response( array( 'items' => $items ) );
	}

	/**
	 * POST /me/shorts/keyword-filters
	 *
	 * @param WP_REST_Request $request Request.
	 * @return WP_REST_Response|WP_Error
	 */
	public function add_keyword_filter( WP_REST_Request $request ) {
		$raw   = (string) ( $request->get_param( 'keyword' ) ?? '' );
		$error = FeedScore::validate_keyword( $raw );

		if ( 'KEYWORD_REQUIRED' === $error ) {
			return new WP_Error(
				'KEYWORD_REQUIRED',
				__( 'Anahtar kelime boş olamaz.', 'animeh' ),
				array( 'status' => 400 )
			);
		}

		if ( 'KEYWORD_TOO_LONG' === $error ) {
			return new WP_Error(
				'KEYWORD_TOO_LONG',
				__( 'Anahtar kelime en fazla 40 karakter olabilir.', 'animeh' ),
				array( 'status' => 400 )
			);
		}

		$viewer  = get_current_user_id();
		$keyword = FeedScore::normalise_keyword( $raw );
		$result  = $this->ranker->add_keyword_filter( $viewer, $keyword );

		if ( is_wp_error( $result ) ) {
			return $result;
		}

		return new WP_REST_Response(
			$this->keyword_payload( $result['row'] ),
			$result['created'] ? 201 : 200
		);
	}

	/**
	 * DELETE /me/shorts/keyword-filters?id=&keyword=
	 *
	 * @param WP_REST_Request $request Request.
	 * @return WP_REST_Response|WP_Error
	 */
	public function delete_keyword_filter( WP_REST_Request $request ) {
		$viewer  = get_current_user_id();
		$raw_id  = $request->get_param( 'id' );
		$raw_kw  = $request->get_param( 'keyword' );
		$id      = null !== $raw_id ? (int) $raw_id : 0;
		$keyword = null !== $raw_kw ? FeedScore::normalise_keyword( (string) $raw_kw ) : '';

		if ( $id <= 0 && '' === $keyword ) {
			return new WP_Error(
				'KEYWORD_REQUIRED',
				__( 'Silinecek filtre kimliği veya anahtar kelime gerekli.', 'animeh' ),
				array( 'status' => 400 )
			);
		}

		$this->ranker->delete_keyword_filter(
			$viewer,
			$id > 0 ? $id : null,
			'' !== $keyword ? $keyword : null
		);

		return new WP_REST_Response( array( 'ok' => true ) );
	}

	/**
	 * POST /me/shorts/feed/reset
	 */
	public function reset_feed(): WP_REST_Response {
		$viewer = get_current_user_id();
		$this->ranker->reset_feed( $viewer );

		return new WP_REST_Response( array( 'ok' => true ) );
	}

	/* ── C3: Watch history ───────────────────────────────────────────── */

	/**
	 * GET /me/shorts/history?offset=&per_page=
	 *
	 * @param WP_REST_Request $request Request.
	 */
	public function history( WP_REST_Request $request ): WP_REST_Response {
		$viewer   = get_current_user_id();
		$offset   = (int) ( $request->get_param( 'offset' ) ?? 0 );
		$per_page = (int) ( $request->get_param( 'per_page' ) ?? 21 );

		$page  = $this->ranker->watch_history( $viewer, $per_page, $offset );
		$items = ( new ShortsController() )->payloads( $page['rows'], $this->shorts, $viewer );

		return new WP_REST_Response(
			array(
				'items'    => $items,
				'has_more' => $page['has_more'],
			)
		);
	}

	/**
	 * DELETE /me/shorts/history
	 */
	public function clear_history(): WP_REST_Response {
		$viewer = get_current_user_id();
		$this->ranker->clear_watch_history( $viewer );

		return new WP_REST_Response( array( 'ok' => true ) );
	}

	/* ── Payload formatting ──────────────────────────────────────────── */

	/**
	 * Format one keyword filter row matching `ShortKeywordFilterDto`.
	 *
	 * @param array<string, mixed> $row DB row.
	 * @return array<string, mixed>
	 */
	private function keyword_payload( array $row ): array {
		return array(
			'id'         => (int) ( $row['id'] ?? 0 ),
			'keyword'    => (string) ( $row['keyword'] ?? '' ),
			'created_at' => (string) ( $row['created_at'] ?? '' ),
		);
	}
}
