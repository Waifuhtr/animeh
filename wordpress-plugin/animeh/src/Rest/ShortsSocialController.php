<?php
/**
 * Share links and the two social verbs a video feed needs: repost and block.
 *
 * Kept apart from ShortsController because none of it touches uploads or the
 * feed: one route resolves a share slug to a video, two move a repost pointer,
 * two more hide an account in both directions.
 *
 * @package Animeh
 */

declare( strict_types = 1 );

namespace Animeh\Rest;

use Animeh\Storage\ShortsRepository;
use WP_Error;
use WP_REST_Request;
use WP_REST_Response;
use WP_REST_Server;

/**
 * Slug resolution, reposts and blocks.
 */
final class ShortsSocialController {

	/**
	 * Register the routes.
	 */
	public function register_routes(): void {
		$namespace = FontsController::NAMESPACE;

		register_rest_route(
			$namespace,
			'/shorts/by-slug/(?P<slug>[A-Za-z0-9_-]+)',
			array(
				'methods'             => WP_REST_Server::READABLE,
				'callback'            => array( $this, 'by_slug' ),
				'permission_callback' => '__return_true',
				'args'                => array(
					'slug' => array( 'required' => true, 'type' => 'string' ),
				),
			)
		);

		register_rest_route(
			$namespace,
			'/shorts/(?P<id>\d+)/repost',
			array(
				array(
					'methods'             => WP_REST_Server::CREATABLE,
					'callback'            => array( $this, 'repost' ),
					'permission_callback' => array( $this, 'signed_in' ),
				),
				array(
					'methods'             => WP_REST_Server::DELETABLE,
					'callback'            => array( $this, 'unrepost' ),
					'permission_callback' => array( $this, 'signed_in' ),
				),
			)
		);

		register_rest_route(
			$namespace,
			'/shorts/users/(?P<id>\d+)/reposts',
			array(
				'methods'             => WP_REST_Server::READABLE,
				'callback'            => array( $this, 'user_reposts' ),
				'permission_callback' => '__return_true',
				'args'                => $this->page_args(),
			)
		);

		register_rest_route(
			$namespace,
			'/shorts/users/(?P<id>\d+)/block',
			array(
				array(
					'methods'             => WP_REST_Server::CREATABLE,
					'callback'            => array( $this, 'block' ),
					'permission_callback' => array( $this, 'signed_in' ),
				),
				array(
					'methods'             => WP_REST_Server::DELETABLE,
					'callback'            => array( $this, 'unblock' ),
					'permission_callback' => array( $this, 'signed_in' ),
				),
			)
		);

		register_rest_route(
			$namespace,
			'/me/shorts/blocked',
			array(
				'methods'             => WP_REST_Server::READABLE,
				'callback'            => array( $this, 'blocked' ),
				'permission_callback' => array( $this, 'signed_in' ),
			)
		);
	}

	/**
	 * A video by its share slug.
	 *
	 * A hidden slug and a missing one answer the same 404, so the endpoint
	 * cannot be used to test whether a private video exists.
	 *
	 * @param WP_REST_Request $request Request.
	 * @return WP_REST_Response|WP_Error
	 */
	public function by_slug( WP_REST_Request $request ) {
		$repo  = new ShortsRepository();
		$short = $repo->find_by_slug( (string) $request->get_param( 'slug' ), get_current_user_id() );

		if ( null === $short || empty( $short['published'] ) ) {
			return self::not_found();
		}

		return new WP_REST_Response( ( new ShortsController() )->present( $short ) );
	}

	/**
	 * Repost a video into my feed.
	 *
	 * @param WP_REST_Request $request Request.
	 * @return WP_REST_Response|WP_Error
	 */
	public function repost( WP_REST_Request $request ) {
		$repo  = new ShortsRepository();
		$id    = (int) $request->get_param( 'id' );
		$me    = get_current_user_id();
		$short = $repo->find( $id, $me );

		if ( null === $short || empty( $short['published'] ) ) {
			return self::not_found();
		}

		$added = $repo->repost( $id, $me );
		$after = $repo->find( $id, $me );

		return new WP_REST_Response(
			array(
				'reposted'     => true,
				'added'        => $added,
				'repost_count' => (int) ( $after['repost_count'] ?? 0 ),
			)
		);
	}

	/**
	 * Take my repost back.
	 *
	 * @param WP_REST_Request $request Request.
	 * @return WP_REST_Response|WP_Error
	 */
	public function unrepost( WP_REST_Request $request ) {
		$repo = new ShortsRepository();
		$id   = (int) $request->get_param( 'id' );
		$me   = get_current_user_id();

		$repo->unrepost( $id, $me );

		$after = $repo->find( $id, $me );

		return new WP_REST_Response(
			array(
				'reposted'     => false,
				'repost_count' => (int) ( $after['repost_count'] ?? 0 ),
			)
		);
	}

	/**
	 * The videos one account reposted.
	 *
	 * @param WP_REST_Request $request Request.
	 * @return WP_REST_Response|WP_Error
	 */
	public function user_reposts( WP_REST_Request $request ) {
		$repo   = new ShortsRepository();
		$user   = (int) $request->get_param( 'id' );
		$viewer = get_current_user_id();
		$rows   = $repo->reposts_by_user( $user, (int) $request->get_param( 'per_page' ), (int) $request->get_param( 'offset' ), $viewer );

		return new WP_REST_Response( array( 'items' => ( new ShortsController() )->payloads( $rows, $repo, $viewer ) ) );
	}

	/**
	 * Block an account.
	 *
	 * @param WP_REST_Request $request Request.
	 * @return WP_REST_Response|WP_Error
	 */
	public function block( WP_REST_Request $request ) {
		$me    = get_current_user_id();
		$other = (int) $request->get_param( 'id' );

		if ( $other === $me || $other <= 0 ) {
			return new WP_Error(
				'animeh_block_self',
				__( 'Kendini engelleyemezsin.', 'animeh' ),
				array( 'status' => 400 )
			);
		}

		( new ShortsRepository() )->block( $me, $other );

		return new WP_REST_Response( array( 'blocked' => true ) );
	}

	/**
	 * Undo a block.
	 *
	 * @param WP_REST_Request $request Request.
	 * @return WP_REST_Response|WP_Error
	 */
	public function unblock( WP_REST_Request $request ) {
		$me    = get_current_user_id();
		$other = (int) $request->get_param( 'id' );

		( new ShortsRepository() )->unblock( $me, $other );

		return new WP_REST_Response( array( 'blocked' => false ) );
	}

	/**
	 * The accounts I blocked.
	 *
	 * @return WP_REST_Response
	 */
	public function blocked(): WP_REST_Response {
		$rows = ( new ShortsRepository() )->blocked_users( get_current_user_id() );
		$out  = array();

		foreach ( $rows as $row ) {
			$user_id = (int) $row['blocked_id'];
			$user    = get_userdata( $user_id );

			$out[] = array(
				'user_id'    => $user_id,
				'name'       => $user instanceof \WP_User ? (string) $user->display_name : '',
				'blocked_at' => (string) $row['created_at'],
			);
		}

		return new WP_REST_Response( array( 'items' => $out ) );
	}

	/**
	 * Only signed-in users may repost or block.
	 *
	 * @return bool|WP_Error
	 */
	public function signed_in() {
		if ( get_current_user_id() > 0 ) {
			return true;
		}

		return new WP_Error(
			'animeh_unauthorized',
			__( 'Giriş yapmalısın.', 'animeh' ),
			array( 'status' => 401 )
		);
	}

	/**
	 * Shared page arguments.
	 *
	 * @return array<string, array<string, mixed>>
	 */
	private function page_args(): array {
		return array(
			'offset'   => array( 'type' => 'integer', 'default' => 0, 'sanitize_callback' => 'absint' ),
			'per_page' => array( 'type' => 'integer', 'default' => 20, 'sanitize_callback' => 'absint' ),
		);
	}

	/**
	 * One answer for hidden and missing.
	 */
	private static function not_found(): WP_Error {
		return new WP_Error(
			'animeh_not_found',
			__( 'Video bulunamadı.', 'animeh' ),
			array( 'status' => 404 )
		);
	}
}
