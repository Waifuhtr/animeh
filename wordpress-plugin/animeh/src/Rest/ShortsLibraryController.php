<?php
/**
 * AnimehTok profile library endpoints (Task B7).
 *
 * Covers pinned profile videos, liked videos tab, favourite collections,
 * ordered creator playlists, and mutual opt-in profile views.
 *
 * @package Animeh
 */

declare( strict_types = 1 );

namespace Animeh\Rest;

use Animeh\Storage\ShortsLibraryRepository;
use Animeh\Storage\ShortsRepository;
use Animeh\Support\ShortPrivacy;
use WP_Error;
use WP_REST_Request;
use WP_REST_Response;
use WP_REST_Server;
use WP_User;

/**
 * REST controller for profile tabs, pins, collections, playlists and profile views.
 */
final class ShortsLibraryController {

	/** User meta enabling public visibility of liked videos (`'1'` = public). */
	public const LIKED_PUBLIC_META = 'animeh_tok_liked_public';

	/** User meta enabling mutual profile view tracking (`'1'` = enabled). */
	public const PROFILE_VIEWS_META = 'animeh_tok_profile_views';

	/** User meta holding the AnimehTok biography. */
	private const BIO_META = 'animeh_tok_bio';

	/** User meta holding the AnimehTok profile link. */
	private const LINK_META = 'animeh_tok_link';

	/** @var ShortsLibraryRepository */
	private ShortsLibraryRepository $library;

	/** @var ShortsRepository */
	private ShortsRepository $shorts;

	/** @var callable(int, string): string */
	private $meta_reader;

	/**
	 * Constructor.
	 *
	 * @param ShortsLibraryRepository|null        $library     Library repository.
	 * @param (callable(int, string): string)|null $meta_reader Optional user-meta reader (for tests).
	 * @param ShortsRepository|null               $shorts      Core shorts repository.
	 */
	public function __construct(
		?ShortsLibraryRepository $library = null,
		?callable $meta_reader = null,
		?ShortsRepository $shorts = null
	) {
		$this->shorts      = $shorts ?? new ShortsRepository();
		$this->library     = $library ?? new ShortsLibraryRepository( $this->shorts );
		$this->meta_reader = $meta_reader ?? static function ( int $user_id, string $key ): string {
			return (string) get_user_meta( $user_id, $key, true );
		};
	}

	/**
	 * Register B7 REST routes.
	 */
	public function register_routes(): void {
		$namespace = FontsController::NAMESPACE;
		$guard     = array( AuthController::class, 'require_login' );

		register_rest_route(
			$namespace,
			'/shorts/users/(?P<id>\d+)/videos',
			array(
				'methods'             => WP_REST_Server::READABLE,
				'callback'            => array( $this, 'user_videos' ),
				'permission_callback' => '__return_true',
				'args'                => array(
					'id'         => array( 'required' => true, 'type' => 'integer', 'sanitize_callback' => 'absint' ),
					'offset'     => array( 'type' => 'integer', 'default' => 0, 'sanitize_callback' => 'absint' ),
					'per_page'   => array( 'type' => 'integer', 'default' => 21, 'sanitize_callback' => 'absint' ),
					'visibility' => array(
						'type'    => 'string',
						'default' => 'all',
						'enum'    => array( 'all', 'private' ),
					),
				),
			)
		);

		register_rest_route(
			$namespace,
			'/shorts/users/(?P<id>\d+)/liked',
			array(
				'methods'             => WP_REST_Server::READABLE,
				'callback'            => array( $this, 'user_liked' ),
				'permission_callback' => '__return_true',
				'args'                => array(
					'id'       => array( 'required' => true, 'type' => 'integer', 'sanitize_callback' => 'absint' ),
					'offset'   => array( 'type' => 'integer', 'default' => 0, 'sanitize_callback' => 'absint' ),
					'per_page' => array( 'type' => 'integer', 'default' => 21, 'sanitize_callback' => 'absint' ),
				),
			)
		);

		register_rest_route(
			$namespace,
			'/shorts/(?P<id>\d+)/pin',
			array(
				array(
					'methods'             => WP_REST_Server::CREATABLE,
					'callback'            => array( $this, 'pin' ),
					'permission_callback' => $guard,
					'args'                => $this->id_arg(),
				),
				array(
					'methods'             => WP_REST_Server::DELETABLE,
					'callback'            => array( $this, 'unpin' ),
					'permission_callback' => $guard,
					'args'                => $this->id_arg(),
				),
			)
		);

		register_rest_route(
			$namespace,
			'/me/shorts/collections',
			array(
				array(
					'methods'             => WP_REST_Server::READABLE,
					'callback'            => array( $this, 'my_collections' ),
					'permission_callback' => $guard,
					'args'                => array(
						'short_id' => array( 'type' => 'integer', 'default' => 0, 'sanitize_callback' => 'absint' ),
					),
				),
				array(
					'methods'             => WP_REST_Server::CREATABLE,
					'callback'            => array( $this, 'create_collection' ),
					'permission_callback' => $guard,
					'args'                => array(
						'name'      => array( 'required' => true, 'type' => 'string', 'sanitize_callback' => 'sanitize_text_field' ),
						'is_public' => array( 'type' => 'boolean', 'default' => false ),
					),
				),
			)
		);

		register_rest_route(
			$namespace,
			'/me/shorts/collections/(?P<id>\d+)',
			array(
				array(
					'methods'             => WP_REST_Server::EDITABLE,
					'callback'            => array( $this, 'update_collection' ),
					'permission_callback' => $guard,
					'args'                => array(
						'id'        => array( 'required' => true, 'type' => 'integer', 'sanitize_callback' => 'absint' ),
						'name'      => array( 'type' => 'string', 'sanitize_callback' => 'sanitize_text_field' ),
						'is_public' => array( 'type' => 'boolean' ),
					),
				),
				array(
					'methods'             => WP_REST_Server::DELETABLE,
					'callback'            => array( $this, 'delete_collection' ),
					'permission_callback' => $guard,
					'args'                => $this->id_arg(),
				),
			)
		);

		register_rest_route(
			$namespace,
			'/me/shorts/collections/(?P<id>\d+)/items/(?P<short>\d+)',
			array(
				array(
					'methods'             => WP_REST_Server::CREATABLE,
					'callback'            => array( $this, 'add_collection_item' ),
					'permission_callback' => $guard,
					'args'                => $this->item_args(),
				),
				array(
					'methods'             => WP_REST_Server::DELETABLE,
					'callback'            => array( $this, 'remove_collection_item' ),
					'permission_callback' => $guard,
					'args'                => $this->item_args(),
				),
			)
		);

		register_rest_route(
			$namespace,
			'/shorts/users/(?P<id>\d+)/collections',
			array(
				'methods'             => WP_REST_Server::READABLE,
				'callback'            => array( $this, 'user_collections' ),
				'permission_callback' => '__return_true',
				'args'                => $this->id_arg(),
			)
		);

		register_rest_route(
			$namespace,
			'/shorts/collections/(?P<id>\d+)',
			array(
				'methods'             => WP_REST_Server::READABLE,
				'callback'            => array( $this, 'show_collection' ),
				'permission_callback' => '__return_true',
				'args'                => array(
					'id'       => array( 'required' => true, 'type' => 'integer', 'sanitize_callback' => 'absint' ),
					'offset'   => array( 'type' => 'integer', 'default' => 0, 'sanitize_callback' => 'absint' ),
					'per_page' => array( 'type' => 'integer', 'default' => 21, 'sanitize_callback' => 'absint' ),
				),
			)
		);

		register_rest_route(
			$namespace,
			'/me/shorts/playlists',
			array(
				array(
					'methods'             => WP_REST_Server::READABLE,
					'callback'            => array( $this, 'my_playlists' ),
					'permission_callback' => $guard,
				),
				array(
					'methods'             => WP_REST_Server::CREATABLE,
					'callback'            => array( $this, 'create_playlist' ),
					'permission_callback' => $guard,
					'args'                => array(
						'name' => array( 'required' => true, 'type' => 'string', 'sanitize_callback' => 'sanitize_text_field' ),
					),
				),
			)
		);

		register_rest_route(
			$namespace,
			'/me/shorts/playlists/(?P<id>\d+)/items',
			array(
				'methods'             => WP_REST_Server::CREATABLE,
				'callback'            => array( $this, 'add_playlist_item' ),
				'permission_callback' => $guard,
				'args'                => array(
					'id'       => array( 'required' => true, 'type' => 'integer', 'sanitize_callback' => 'absint' ),
					'short_id' => array( 'required' => true, 'type' => 'integer', 'sanitize_callback' => 'absint' ),
					'position' => array( 'type' => 'integer' ),
				),
			)
		);

		register_rest_route(
			$namespace,
			'/me/shorts/playlists/(?P<id>\d+)/items/(?P<short>\d+)',
			array(
				'methods'             => WP_REST_Server::DELETABLE,
				'callback'            => array( $this, 'remove_playlist_item' ),
				'permission_callback' => $guard,
				'args'                => $this->item_args(),
			)
		);

		register_rest_route(
			$namespace,
			'/shorts/playlists/(?P<id>\d+)',
			array(
				'methods'             => WP_REST_Server::READABLE,
				'callback'            => array( $this, 'show_playlist' ),
				'permission_callback' => '__return_true',
				'args'                => array(
					'id'       => array( 'required' => true, 'type' => 'integer', 'sanitize_callback' => 'absint' ),
					'offset'   => array( 'type' => 'integer', 'default' => 0, 'sanitize_callback' => 'absint' ),
					'per_page' => array( 'type' => 'integer', 'default' => 30, 'sanitize_callback' => 'absint' ),
				),
			)
		);

		register_rest_route(
			$namespace,
			'/shorts/users/(?P<id>\d+)/view-profile',
			array(
				'methods'             => WP_REST_Server::CREATABLE,
				'callback'            => array( $this, 'record_profile_view' ),
				'permission_callback' => $guard,
				'args'                => $this->id_arg(),
			)
		);

		register_rest_route(
			$namespace,
			'/me/shorts/profile-views',
			array(
				'methods'             => WP_REST_Server::READABLE,
				'callback'            => array( $this, 'profile_views' ),
				'permission_callback' => $guard,
				'args'                => array(
					'offset'   => array( 'type' => 'integer', 'default' => 0, 'sanitize_callback' => 'absint' ),
					'per_page' => array( 'type' => 'integer', 'default' => 30, 'sanitize_callback' => 'absint' ),
				),
			)
		);
	}

	/* ── Profile videos, liked videos, pinning ───────────────────────── */

	/**
	 * GET /shorts/users/{id}/videos
	 *
	 * @param WP_REST_Request $request Request.
	 * @return WP_REST_Response|WP_Error
	 */
	public function user_videos( WP_REST_Request $request ) {
		$target = (int) $request->get_param( 'id' );
		if ( ! get_userdata( $target ) instanceof WP_User ) {
			return $this->not_found( __( 'Kullanıcı bulunamadı.', 'animeh' ) );
		}

		$viewer     = get_current_user_id();
		$per_page   = (int) ( $request->get_param( 'per_page' ) ?? 21 );
		$offset     = (int) ( $request->get_param( 'offset' ) ?? 0 );
		$visibility = 'private' === (string) $request->get_param( 'visibility' ) ? 'private' : 'all';

		$page = $this->library->user_videos( $target, $viewer, $per_page, $offset, $visibility );

		return new WP_REST_Response(
			array(
				'items'    => $this->hydrate_shorts( $page['rows'], $viewer ),
				'has_more' => $page['has_more'],
			)
		);
	}

	/**
	 * GET /shorts/users/{id}/liked
	 *
	 * @param WP_REST_Request $request Request.
	 * @return WP_REST_Response|WP_Error
	 */
	public function user_liked( WP_REST_Request $request ) {
		$target = (int) $request->get_param( 'id' );
		if ( ! get_userdata( $target ) instanceof WP_User ) {
			return $this->not_found( __( 'Kullanıcı bulunamadı.', 'animeh' ) );
		}

		$viewer       = get_current_user_id();
		$owner_public = '1' === $this->read_meta( $target, self::LIKED_PUBLIC_META );

		if ( ! ShortsLibraryRepository::liked_tab_visible( $target, $viewer, $owner_public ) ) {
			return new WP_Error(
				'LIKED_PRIVATE',
				__( 'Bu kullanıcının beğendikleri gizli.', 'animeh' ),
				array( 'status' => 403 )
			);
		}

		$per_page = (int) ( $request->get_param( 'per_page' ) ?? 21 );
		$offset   = (int) ( $request->get_param( 'offset' ) ?? 0 );
		$page     = $this->library->user_liked( $target, $viewer, $per_page, $offset );

		return new WP_REST_Response(
			array(
				'items'     => $this->hydrate_shorts( $page['rows'], $viewer ),
				'is_public' => $owner_public,
				'has_more'  => $page['has_more'],
			)
		);
	}

	/**
	 * POST /shorts/{id}/pin
	 *
	 * @param WP_REST_Request $request Request.
	 * @return WP_REST_Response|WP_Error
	 */
	public function pin( WP_REST_Request $request ) {
		$viewer   = get_current_user_id();
		$short_id = (int) $request->get_param( 'id' );
		$short    = $this->shorts->find( $short_id, $viewer );

		if ( null === $short ) {
			return $this->not_found( __( 'Video bulunamadı.', 'animeh' ) );
		}

		if ( (int) $short['user_id'] !== $viewer ) {
			return $this->forbidden( __( 'Yalnızca kendi videonu sabitleyebilirsin.', 'animeh' ) );
		}

		$already = ! empty( $short['pinned_at'] );
		$current = $this->library->pinned_count( $viewer );

		if ( ! ShortsLibraryRepository::can_pin( $current, $already ) ) {
			return new WP_Error(
				'PIN_LIMIT',
				__( 'En fazla 3 video sabitleyebilirsin.', 'animeh' ),
				array( 'status' => 409 )
			);
		}

		$pinned_at = $already ? (string) $short['pinned_at'] : $this->library->pin( $short_id, $viewer );
		$count     = $already ? $current : $current + 1;

		return new WP_REST_Response(
			array(
				'pinned'       => true,
				'pinned_at'    => $pinned_at,
				'pinned_count' => $count,
			)
		);
	}

	/**
	 * DELETE /shorts/{id}/pin
	 *
	 * @param WP_REST_Request $request Request.
	 * @return WP_REST_Response|WP_Error
	 */
	public function unpin( WP_REST_Request $request ) {
		$viewer   = get_current_user_id();
		$short_id = (int) $request->get_param( 'id' );
		$short    = $this->shorts->find( $short_id, $viewer );

		if ( null === $short ) {
			return $this->not_found( __( 'Video bulunamadı.', 'animeh' ) );
		}

		if ( (int) $short['user_id'] !== $viewer ) {
			return $this->forbidden( __( 'Yalnızca kendi videonun sabitini kaldırabilirsin.', 'animeh' ) );
		}

		$this->library->unpin( $short_id, $viewer );

		return new WP_REST_Response(
			array(
				'pinned'       => false,
				'pinned_at'    => null,
				'pinned_count' => $this->library->pinned_count( $viewer ),
			)
		);
	}

	/* ── Collections ─────────────────────────────────────────────────── */

	/**
	 * GET /me/shorts/collections
	 *
	 * @param WP_REST_Request|null $request Request (optional `short_id`).
	 */
	public function my_collections( ?WP_REST_Request $request = null ): WP_REST_Response {
		$viewer   = get_current_user_id();
		$short_id = null === $request ? 0 : (int) ( $request->get_param( 'short_id' ) ?? 0 );
		$rows     = $this->library->collections_by_user( $viewer, false );

		return new WP_REST_Response(
			array( 'items' => $this->collection_payloads( $rows, $viewer, $short_id ) )
		);
	}

	/**
	 * POST /me/shorts/collections
	 *
	 * @param WP_REST_Request $request Request.
	 * @return WP_REST_Response|WP_Error
	 */
	public function create_collection( WP_REST_Request $request ) {
		$raw_name = (string) ( $request->get_param( 'name' ) ?? '' );
		$name_err = $this->check_name( $raw_name );
		if ( is_wp_error( $name_err ) ) {
			return $name_err;
		}

		$viewer    = get_current_user_id();
		$name      = trim( $raw_name );
		$is_public = ShortPrivacy::flag( $request->get_param( 'is_public' ) ?? false );
		$id        = $this->library->create_collection( $viewer, $name, $is_public );

		if ( is_wp_error( $id ) ) {
			return $id;
		}

		$row = $this->library->find_collection( $id );
		$dto = $this->collection_payload(
			$row ?? array(
				'id'         => $id,
				'user_id'    => $viewer,
				'name'       => $name,
				'is_public'  => $is_public ? 1 : 0,
				'created_at' => current_time( 'mysql', true ),
			),
			0
		);

		return new WP_REST_Response( $dto, 201 );
	}

	/**
	 * PUT /me/shorts/collections/{id}
	 *
	 * @param WP_REST_Request $request Request.
	 * @return WP_REST_Response|WP_Error
	 */
	public function update_collection( WP_REST_Request $request ) {
		$viewer = get_current_user_id();
		$id     = (int) $request->get_param( 'id' );
		$row    = $this->library->find_collection( $id );

		if ( null === $row ) {
			return $this->not_found( __( 'Koleksiyon bulunamadı.', 'animeh' ) );
		}

		if ( (int) $row['user_id'] !== $viewer ) {
			return $this->forbidden( __( 'Bu koleksiyon senin değil.', 'animeh' ) );
		}

		$updates  = array();
		$raw_name = $request->get_param( 'name' );

		if ( null !== $raw_name ) {
			$name_err = $this->check_name( (string) $raw_name );
			if ( is_wp_error( $name_err ) ) {
				return $name_err;
			}
			$updates['name'] = trim( (string) $raw_name );
		}

		$raw_public = $request->get_param( 'is_public' );
		if ( null !== $raw_public ) {
			$updates['is_public'] = ShortPrivacy::flag( $raw_public ) ? 1 : 0;
		}

		$this->library->update_collection( $id, $updates );

		$fresh  = $this->library->find_collection( $id ) ?? array_merge( $row, $updates );
		$counts = $this->library->collection_item_counts( array( $id ), $viewer );

		return new WP_REST_Response( $this->collection_payload( $fresh, $counts[ $id ] ?? 0 ) );
	}

	/**
	 * DELETE /me/shorts/collections/{id}
	 *
	 * @param WP_REST_Request $request Request.
	 * @return WP_REST_Response|WP_Error
	 */
	public function delete_collection( WP_REST_Request $request ) {
		$viewer = get_current_user_id();
		$id     = (int) $request->get_param( 'id' );
		$row    = $this->library->find_collection( $id );

		if ( null === $row ) {
			return $this->not_found( __( 'Koleksiyon bulunamadı.', 'animeh' ) );
		}

		if ( (int) $row['user_id'] !== $viewer ) {
			return $this->forbidden( __( 'Bu koleksiyon senin değil.', 'animeh' ) );
		}

		$this->library->delete_collection( $id );

		return new WP_REST_Response( array( 'ok' => true ) );
	}

	/**
	 * POST /me/shorts/collections/{id}/items/{short}
	 *
	 * @param WP_REST_Request $request Request.
	 * @return WP_REST_Response|WP_Error
	 */
	public function add_collection_item( WP_REST_Request $request ) {
		$viewer        = get_current_user_id();
		$collection_id = (int) $request->get_param( 'id' );
		$short_id      = (int) $request->get_param( 'short' );
		$collection    = $this->library->find_collection( $collection_id );

		if ( null === $collection ) {
			return $this->not_found( __( 'Koleksiyon bulunamadı.', 'animeh' ) );
		}

		if ( (int) $collection['user_id'] !== $viewer ) {
			return $this->forbidden( __( 'Bu koleksiyon senin değil.', 'animeh' ) );
		}

		$short = $this->shorts->find( $short_id, $viewer );
		if ( null === $short ) {
			return $this->not_found( __( 'Video bulunamadı.', 'animeh' ) );
		}

		if ( $this->library->blocked_between( $viewer, (int) $short['user_id'] ) ) {
			return $this->blocked();
		}

		$this->library->add_collection_item( $collection_id, $short_id );
		$counts = $this->library->collection_item_counts( array( $collection_id ), $viewer );

		return new WP_REST_Response(
			array(
				'ok'            => true,
				'collection_id' => $collection_id,
				'short_id'      => $short_id,
				'item_count'    => $counts[ $collection_id ] ?? 0,
			)
		);
	}

	/**
	 * DELETE /me/shorts/collections/{id}/items/{short}
	 *
	 * @param WP_REST_Request $request Request.
	 * @return WP_REST_Response|WP_Error
	 */
	public function remove_collection_item( WP_REST_Request $request ) {
		$viewer        = get_current_user_id();
		$collection_id = (int) $request->get_param( 'id' );
		$short_id      = (int) $request->get_param( 'short' );
		$collection    = $this->library->find_collection( $collection_id );

		if ( null === $collection ) {
			return $this->not_found( __( 'Koleksiyon bulunamadı.', 'animeh' ) );
		}

		if ( (int) $collection['user_id'] !== $viewer ) {
			return $this->forbidden( __( 'Bu koleksiyon senin değil.', 'animeh' ) );
		}

		$this->library->remove_collection_item( $collection_id, $short_id );
		$counts = $this->library->collection_item_counts( array( $collection_id ), $viewer );

		return new WP_REST_Response(
			array(
				'ok'            => true,
				'collection_id' => $collection_id,
				'short_id'      => $short_id,
				'item_count'    => $counts[ $collection_id ] ?? 0,
			)
		);
	}

	/**
	 * GET /shorts/users/{id}/collections
	 *
	 * @param WP_REST_Request $request Request.
	 * @return WP_REST_Response|WP_Error
	 */
	public function user_collections( WP_REST_Request $request ) {
		$target = (int) $request->get_param( 'id' );
		if ( ! get_userdata( $target ) instanceof WP_User ) {
			return $this->not_found( __( 'Kullanıcı bulunamadı.', 'animeh' ) );
		}

		$viewer      = get_current_user_id();
		$public_only = ( $viewer <= 0 || $viewer !== $target );
		$rows        = $this->library->collections_by_user( $target, $public_only );

		return new WP_REST_Response(
			array( 'items' => $this->collection_payloads( $rows, $viewer ) )
		);
	}

	/**
	 * GET /shorts/collections/{id}
	 *
	 * @param WP_REST_Request $request Request.
	 * @return WP_REST_Response|WP_Error
	 */
	public function show_collection( WP_REST_Request $request ) {
		$viewer = get_current_user_id();
		$id     = (int) $request->get_param( 'id' );
		$row    = $this->library->find_collection( $id );

		if ( null === $row ) {
			return $this->not_found( __( 'Koleksiyon bulunamadı.', 'animeh' ) );
		}

		$is_owner = $viewer > 0 && (int) $row['user_id'] === $viewer;
		if ( empty( $row['is_public'] ) && ! $is_owner ) {
			return $this->not_found( __( 'Koleksiyon bulunamadı.', 'animeh' ) );
		}

		$per_page = (int) ( $request->get_param( 'per_page' ) ?? 21 );
		$offset   = (int) ( $request->get_param( 'offset' ) ?? 0 );
		$page     = $this->library->collection_items( $id, $viewer, $per_page, $offset );
		$counts   = $this->library->collection_item_counts( array( $id ), $viewer );

		return new WP_REST_Response(
			array(
				'collection' => $this->collection_payload( $row, $counts[ $id ] ?? 0 ),
				'items'      => $this->hydrate_shorts( $page['rows'], $viewer ),
				'has_more'   => $page['has_more'],
			)
		);
	}

	/* ── Playlists ───────────────────────────────────────────────────── */

	/**
	 * GET /me/shorts/playlists
	 */
	public function my_playlists(): WP_REST_Response {
		$viewer = get_current_user_id();
		$rows   = $this->library->playlists_by_user( $viewer );

		return new WP_REST_Response(
			array( 'items' => $this->playlist_payloads( $rows, $viewer ) )
		);
	}

	/**
	 * POST /me/shorts/playlists
	 *
	 * @param WP_REST_Request $request Request.
	 * @return WP_REST_Response|WP_Error
	 */
	public function create_playlist( WP_REST_Request $request ) {
		$raw_name = (string) ( $request->get_param( 'name' ) ?? '' );
		$name_err = $this->check_name( $raw_name );
		if ( is_wp_error( $name_err ) ) {
			return $name_err;
		}

		$viewer = get_current_user_id();
		$name   = trim( $raw_name );
		$id     = $this->library->create_playlist( $viewer, $name );

		if ( is_wp_error( $id ) ) {
			return $id;
		}

		$row = $this->library->find_playlist( $id );
		$dto = $this->playlist_payload(
			$row ?? array(
				'id'         => $id,
				'user_id'    => $viewer,
				'name'       => $name,
				'created_at' => current_time( 'mysql', true ),
			),
			0
		);

		return new WP_REST_Response( $dto, 201 );
	}

	/**
	 * POST /me/shorts/playlists/{id}/items
	 *
	 * @param WP_REST_Request $request Request.
	 * @return WP_REST_Response|WP_Error
	 */
	public function add_playlist_item( WP_REST_Request $request ) {
		$viewer      = get_current_user_id();
		$playlist_id = (int) $request->get_param( 'id' );
		$short_id    = (int) $request->get_param( 'short_id' );
		$playlist    = $this->library->find_playlist( $playlist_id );

		if ( null === $playlist ) {
			return $this->not_found( __( 'Oynatma listesi bulunamadı.', 'animeh' ) );
		}

		if ( (int) $playlist['user_id'] !== $viewer ) {
			return $this->forbidden( __( 'Bu oynatma listesi senin değil.', 'animeh' ) );
		}

		$short = $this->shorts->find( $short_id, $viewer );
		if ( null === $short ) {
			return $this->not_found( __( 'Video bulunamadı.', 'animeh' ) );
		}

		if ( (int) $short['user_id'] !== $viewer ) {
			return new WP_Error(
				'NOT_YOUR_VIDEO',
				__( 'Oynatma listesine yalnızca kendi videolarını ekleyebilirsin.', 'animeh' ),
				array( 'status' => 403 )
			);
		}

		$raw_pos  = $request->get_param( 'position' );
		$position = null === $raw_pos ? null : max( 0, (int) $raw_pos );
		$stored   = $this->library->upsert_playlist_item( $playlist_id, $short_id, $position );
		$counts   = $this->library->playlist_item_counts( array( $playlist_id ), $viewer );

		return new WP_REST_Response(
			array(
				'ok'          => true,
				'playlist_id' => $playlist_id,
				'short_id'    => $short_id,
				'position'    => $stored,
				'item_count'  => $counts[ $playlist_id ] ?? 0,
			)
		);
	}

	/**
	 * DELETE /me/shorts/playlists/{id}/items/{short}
	 *
	 * @param WP_REST_Request $request Request.
	 * @return WP_REST_Response|WP_Error
	 */
	public function remove_playlist_item( WP_REST_Request $request ) {
		$viewer      = get_current_user_id();
		$playlist_id = (int) $request->get_param( 'id' );
		$short_id    = (int) $request->get_param( 'short' );
		$playlist    = $this->library->find_playlist( $playlist_id );

		if ( null === $playlist ) {
			return $this->not_found( __( 'Oynatma listesi bulunamadı.', 'animeh' ) );
		}

		if ( (int) $playlist['user_id'] !== $viewer ) {
			return $this->forbidden( __( 'Bu oynatma listesi senin değil.', 'animeh' ) );
		}

		$this->library->remove_playlist_item( $playlist_id, $short_id );
		$counts = $this->library->playlist_item_counts( array( $playlist_id ), $viewer );

		return new WP_REST_Response(
			array(
				'ok'          => true,
				'playlist_id' => $playlist_id,
				'short_id'    => $short_id,
				'item_count'  => $counts[ $playlist_id ] ?? 0,
			)
		);
	}

	/**
	 * GET /shorts/playlists/{id}
	 *
	 * @param WP_REST_Request $request Request.
	 * @return WP_REST_Response|WP_Error
	 */
	public function show_playlist( WP_REST_Request $request ) {
		$viewer   = get_current_user_id();
		$id       = (int) $request->get_param( 'id' );
		$playlist = $this->library->find_playlist( $id );

		if ( null === $playlist ) {
			return $this->not_found( __( 'Oynatma listesi bulunamadı.', 'animeh' ) );
		}

		$per_page = (int) ( $request->get_param( 'per_page' ) ?? 30 );
		$offset   = (int) ( $request->get_param( 'offset' ) ?? 0 );
		$page     = $this->library->playlist_items( $id, $viewer, $per_page, $offset );
		$counts   = $this->library->playlist_item_counts( array( $id ), $viewer );

		return new WP_REST_Response(
			array(
				'playlist' => $this->playlist_payload( $playlist, $counts[ $id ] ?? 0 ),
				'items'    => $this->hydrate_shorts( $page['rows'], $viewer ),
				'has_more' => $page['has_more'],
			)
		);
	}

	/* ── Profile views ───────────────────────────────────────────────── */

	/**
	 * POST /shorts/users/{id}/view-profile
	 *
	 * @param WP_REST_Request $request Request.
	 * @return WP_REST_Response|WP_Error
	 */
	public function record_profile_view( WP_REST_Request $request ) {
		$owner_id  = (int) $request->get_param( 'id' );
		$viewer_id = get_current_user_id();

		if ( ! get_userdata( $owner_id ) instanceof WP_User ) {
			return $this->not_found( __( 'Kullanıcı bulunamadı.', 'animeh' ) );
		}

		if ( $viewer_id === $owner_id ) {
			return new WP_REST_Response( array( 'recorded' => false ) );
		}

		if ( $this->library->blocked_between( $viewer_id, $owner_id ) ) {
			return $this->blocked();
		}

		$viewer_on = '1' === $this->read_meta( $viewer_id, self::PROFILE_VIEWS_META );
		$owner_on  = '1' === $this->read_meta( $owner_id, self::PROFILE_VIEWS_META );

		if ( ! ShortsLibraryRepository::profile_views_allowed( $viewer_on, $owner_on, $viewer_id, $owner_id ) ) {
			return new WP_REST_Response( array( 'recorded' => false ) );
		}

		$day = $this->library->record_profile_view( $owner_id, $viewer_id );

		return new WP_REST_Response(
			array(
				'recorded' => true,
				'day'      => $day,
			)
		);
	}

	/**
	 * GET /me/shorts/profile-views
	 *
	 * @param WP_REST_Request $request Request.
	 * @return WP_REST_Response|WP_Error
	 */
	public function profile_views( WP_REST_Request $request ) {
		$owner_id = get_current_user_id();
		$enabled  = '1' === $this->read_meta( $owner_id, self::PROFILE_VIEWS_META );

		if ( ! $enabled ) {
			return new WP_Error(
				'PROFILE_VIEWS_OFF',
				__( 'Profil görüntüleme geçmişi kapalı.', 'animeh' ),
				array( 'status' => 403 )
			);
		}

		$per_page = (int) ( $request->get_param( 'per_page' ) ?? 30 );
		$offset   = (int) ( $request->get_param( 'offset' ) ?? 0 );
		$page     = $this->library->profile_views( $owner_id, $per_page, $offset );

		$people = array();
		$items  = array();

		foreach ( $page['rows'] as $row ) {
			$viewer_id = (int) $row['viewer_id'];

			// Respect mutual opt-in if the visitor later turned the setting off.
			if ( '1' !== $this->read_meta( $viewer_id, self::PROFILE_VIEWS_META ) ) {
				continue;
			}

			if ( ! isset( $people[ $viewer_id ] ) ) {
				$people[ $viewer_id ] = $this->user_payload( $viewer_id );
			}

			$items[] = array(
				'viewer' => $people[ $viewer_id ],
				'day'    => (string) $row['day'],
			);
		}

		return new WP_REST_Response(
			array(
				'enabled'  => true,
				'items'    => $items,
				'has_more' => $page['has_more'],
			)
		);
	}

	/* ── Payload helpers ─────────────────────────────────────────────── */

	/**
	 * Convert database short rows to `ShortDto` arrays without duplicating
	 * `ShortsController`'s formatting logic.
	 *
	 * Uses `ShortsController::payloads()` when exposed as public (requested
	 * from Lane 1); until then delegates to `ShortsController::show()` per row.
	 *
	 * @param array<int, array<string, mixed>> $rows   Short rows.
	 * @param int                              $viewer Viewer user id.
	 * @return array<int, array<string, mixed>>
	 */
	private function hydrate_shorts( array $rows, int $viewer ): array {
		if ( array() === $rows ) {
			return array();
		}

		$controller = new ShortsController();

		if ( is_callable( array( $controller, 'payloads' ) ) ) {
			$dtos = $controller->payloads( $rows, $this->shorts, $viewer );
			return $this->attach_library_fields( $dtos, $rows );
		}

		$out = array();
		foreach ( $rows as $row ) {
			$response = $controller->show( new WP_REST_Request( array( 'id' => (int) $row['id'] ) ) );
			if ( $response instanceof WP_Error ) {
				continue;
			}
			$dto = $response->get_data();
			if ( is_array( $dto ) ) {
				$dto['pinned']    = ! empty( $row['pinned_at'] );
				$dto['pinned_at'] = isset( $row['pinned_at'] ) && '' !== (string) $row['pinned_at']
					? (string) $row['pinned_at']
					: null;
				if ( array_key_exists( 'playlist_position', $row ) ) {
					$dto['position'] = (int) $row['playlist_position'];
				}
				$out[] = $dto;
			}
		}

		return $out;
	}

	/**
	 * Attach pinned/position metadata onto batched DTOs.
	 *
	 * @param array<int, array<string, mixed>> $dtos Formatted DTOs.
	 * @param array<int, array<string, mixed>> $rows Raw DB rows.
	 * @return array<int, array<string, mixed>>
	 */
	private function attach_library_fields( array $dtos, array $rows ): array {
		$by_id = array();
		foreach ( $rows as $row ) {
			$by_id[ (int) $row['id'] ] = $row;
		}

		foreach ( $dtos as &$dto ) {
			$row = $by_id[ (int) ( $dto['id'] ?? 0 ) ] ?? null;
			if ( null === $row ) {
				continue;
			}
			if ( ! array_key_exists( 'pinned', $dto ) ) {
				$dto['pinned'] = ! empty( $row['pinned_at'] );
			}
			if ( ! array_key_exists( 'pinned_at', $dto ) ) {
				$dto['pinned_at'] = isset( $row['pinned_at'] ) && '' !== (string) $row['pinned_at']
					? (string) $row['pinned_at']
					: null;
			}
			if ( array_key_exists( 'playlist_position', $row ) ) {
				$dto['position'] = (int) $row['playlist_position'];
			}
		}
		unset( $dto );

		return $dtos;
	}

	/**
	 * Format a list of collections with batched visible item counts and optional `contains` flag.
	 *
	 * @param array<int, array<string, mixed>> $rows     Collection rows.
	 * @param int                              $viewer   Viewer user id.
	 * @param int                              $short_id Optional short id to check membership for.
	 * @return array<int, array<string, mixed>>
	 */
	private function collection_payloads( array $rows, int $viewer, int $short_id = 0 ): array {
		$ids       = array_map( static fn( array $r ): int => (int) $r['id'], $rows );
		$counts    = $this->library->collection_item_counts( $ids, $viewer );
		$contained = $short_id > 0 ? $this->library->collection_ids_containing( $ids, $short_id ) : array();
		$out       = array();

		foreach ( $rows as $row ) {
			$id       = (int) $row['id'];
			$contains = $short_id > 0 ? isset( $contained[ $id ] ) : null;
			$out[]    = $this->collection_payload( $row, $counts[ $id ] ?? 0, $contains );
		}

		return $out;
	}

	/**
	 * Format one collection DTO.
	 *
	 * @param array<string, mixed> $row      Collection row.
	 * @param int                  $count    Visible item count.
	 * @param bool|null            $contains Whether the requested short is in this collection (null to omit).
	 * @return array<string, mixed>
	 */
	private function collection_payload( array $row, int $count, ?bool $contains = null ): array {
		$payload = array(
			'id'         => (int) $row['id'],
			'user_id'    => (int) $row['user_id'],
			'name'       => (string) $row['name'],
			'is_public'  => (bool) (int) $row['is_public'],
			'item_count' => $count,
			'created_at' => (string) $row['created_at'],
		);

		if ( null !== $contains ) {
			$payload['contains'] = $contains;
		}

		return $payload;
	}

	/**
	 * Format a list of playlists with batched visible item counts.
	 *
	 * @param array<int, array<string, mixed>> $rows   Playlist rows.
	 * @param int                              $viewer Viewer user id.
	 * @return array<int, array<string, mixed>>
	 */
	private function playlist_payloads( array $rows, int $viewer ): array {
		$ids    = array_map( static fn( array $r ): int => (int) $r['id'], $rows );
		$counts = $this->library->playlist_item_counts( $ids, $viewer );
		$out    = array();

		foreach ( $rows as $row ) {
			$id    = (int) $row['id'];
			$out[] = $this->playlist_payload( $row, $counts[ $id ] ?? 0 );
		}

		return $out;
	}

	/**
	 * Format one playlist DTO.
	 *
	 * @param array<string, mixed> $row   Playlist row.
	 * @param int                  $count Visible item count.
	 * @return array<string, mixed>
	 */
	private function playlist_payload( array $row, int $count ): array {
		return array(
			'id'         => (int) $row['id'],
			'user_id'    => (int) $row['user_id'],
			'name'       => (string) $row['name'],
			'item_count' => $count,
			'created_at' => (string) $row['created_at'],
		);
	}

	/**
	 * Format a creator/viewer block matching `ShortCreatorDto`.
	 *
	 * @param int $user_id Account id.
	 * @return array<string, mixed>
	 */
	private function user_payload( int $user_id ): array {
		$user = get_userdata( $user_id );

		if ( ! $user instanceof WP_User ) {
			return array(
				'id'           => 0,
				'username'     => '',
				'display_name' => __( 'Silinmiş hesap', 'animeh' ),
				'avatar'       => '',
				'bio'          => '',
				'link'         => '',
			);
		}

		return array(
			'id'           => $user_id,
			'username'     => (string) $user->user_login,
			'display_name' => (string) $user->display_name,
			'avatar'       => AuthController::avatar_url( $user_id ),
			'bio'          => $this->read_meta( $user_id, self::BIO_META ),
			'link'         => $this->read_meta( $user_id, self::LINK_META ),
		);
	}

	/* ── Validation & error helpers ──────────────────────────────────── */

	/**
	 * Validate collection/playlist name and convert failures to WP_Error.
	 *
	 * @param string $raw Raw name.
	 * @return true|WP_Error
	 */
	private function check_name( string $raw ) {
		$code = ShortsLibraryRepository::validate_name( $raw );

		if ( 'NAME_REQUIRED' === $code ) {
			return new WP_Error(
				'NAME_REQUIRED',
				__( 'Ad boş olamaz.', 'animeh' ),
				array( 'status' => 400 )
			);
		}

		if ( 'NAME_TOO_LONG' === $code ) {
			return new WP_Error(
				'NAME_TOO_LONG',
				__( 'Ad en fazla 40 karakter olabilir.', 'animeh' ),
				array( 'status' => 400 )
			);
		}

		return true;
	}

	/**
	 * Read user meta through the injected reader.
	 *
	 * @param int    $user_id Account id.
	 * @param string $key     Meta key.
	 */
	private function read_meta( int $user_id, string $key ): string {
		$reader = $this->meta_reader;
		return (string) $reader( $user_id, $key );
	}

	/**
	 * Shared `id` path argument definition.
	 *
	 * @return array<string, array<string, mixed>>
	 */
	private function id_arg(): array {
		return array(
			'id' => array( 'required' => true, 'type' => 'integer', 'sanitize_callback' => 'absint' ),
		);
	}

	/**
	 * Shared `id` + `short` path arguments.
	 *
	 * @return array<string, array<string, mixed>>
	 */
	private function item_args(): array {
		return array(
			'id'    => array( 'required' => true, 'type' => 'integer', 'sanitize_callback' => 'absint' ),
			'short' => array( 'required' => true, 'type' => 'integer', 'sanitize_callback' => 'absint' ),
		);
	}

	/**
	 * 404 helper.
	 *
	 * @param string $message Error message.
	 */
	private function not_found( string $message ): WP_Error {
		return new WP_Error( 'NOT_FOUND', $message, array( 'status' => 404 ) );
	}

	/**
	 * 403 helper.
	 *
	 * @param string $message Error message.
	 */
	private function forbidden( string $message ): WP_Error {
		return new WP_Error( 'FORBIDDEN', $message, array( 'status' => 403 ) );
	}

	/**
	 * 403 BLOCKED helper.
	 */
	private function blocked(): WP_Error {
		return new WP_Error(
			'BLOCKED',
			__( 'Bu işlem engellenen kullanıcı nedeniyle yapılamıyor.', 'animeh' ),
			array( 'status' => 403 )
		);
	}
}
