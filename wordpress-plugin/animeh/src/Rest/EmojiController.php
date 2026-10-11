<?php
/**
 * Custom emojis.
 *
 * Anyone may read the list — it is drawn in reviews that are public — and only
 * an administrator may change it, like the frame shop.
 *
 * @package Animeh
 */

declare( strict_types = 1 );

namespace Animeh\Rest;

use Animeh\Storage\EmojiRepository;
use Animeh\Storage\LogRepository;
use WP_Error;
use WP_REST_Request;
use WP_REST_Response;
use WP_REST_Server;

/**
 * The emoji endpoints.
 */
final class EmojiController {

	public function register_routes(): void {
		$namespace = FontsController::NAMESPACE;
		$manage    = array( Permissions::class, 'require_manage' );

		register_rest_route(
			$namespace,
			'/emojis',
			array(
				'methods'             => WP_REST_Server::READABLE,
				'callback'            => array( $this, 'list' ),
				'permission_callback' => '__return_true',
			)
		);

		register_rest_route(
			$namespace,
			'/admin/emojis',
			array(
				array(
					'methods'             => WP_REST_Server::READABLE,
					'callback'            => array( $this, 'list' ),
					'permission_callback' => $manage,
				),
				array(
					'methods'             => WP_REST_Server::CREATABLE,
					'callback'            => array( $this, 'upload' ),
					'permission_callback' => $manage,
				),
			)
		);

		register_rest_route(
			$namespace,
			'/admin/emojis/(?P<id>\d+)',
			array(
				array(
					'methods'             => WP_REST_Server::CREATABLE,
					'callback'            => array( $this, 'rename' ),
					'permission_callback' => $manage,
					'args'                => array(
						'id'   => array( 'type' => 'integer', 'sanitize_callback' => 'absint' ),
						'name' => array( 'type' => 'string', 'required' => true ),
					),
				),
				array(
					'methods'             => WP_REST_Server::DELETABLE,
					'callback'            => array( $this, 'delete' ),
					'permission_callback' => $manage,
					'args'                => array(
						'id' => array( 'type' => 'integer', 'sanitize_callback' => 'absint' ),
					),
				),
			)
		);
	}

	/**
	 * The whole list, with a revision number the app caches against.
	 */
	public function list(): WP_REST_Response {
		return new WP_REST_Response(
			array(
				'version' => EmojiRepository::version(),
				'emojis'  => array_map( array( EmojiRepository::class, 'payload' ), EmojiRepository::all() ),
			)
		);
	}

	/**
	 * Add one emoji, or a batch (`file[]`).
	 *
	 * @param WP_REST_Request $request Request.
	 * @return WP_REST_Response|WP_Error
	 */
	public function upload( WP_REST_Request $request ) {
		$files   = $request->get_file_params();
		$uploads = self::uploads( $files['file'] ?? null );

		if ( array() === $uploads ) {
			return new WP_Error( 'animeh_emoji_no_file', __( 'Dosya gelmedi.', 'animeh' ), array( 'status' => 400 ) );
		}

		// A typed name only makes sense for a single file; a batch is named
		// from its file names.
		$single = 1 === count( $uploads );

		$added  = array();
		$failed = array();

		foreach ( $uploads as $file ) {
			$stored = EmojiRepository::store(
				(string) $file['tmp_name'],
				(string) ( $file['name'] ?? 'emoji' ),
				$single ? (string) $request->get_param( 'name' ) : ''
			);

			if ( $stored instanceof WP_Error ) {
				$failed[] = array(
					'filename' => (string) ( $file['name'] ?? '' ),
					'message'  => $stored->get_error_message(),
				);
				continue;
			}

			$added[] = EmojiRepository::payload( $stored );
		}

		if ( array() === $added ) {
			return new WP_Error(
				'animeh_emoji_all_failed',
				$failed[0]['message'] ?? __( 'Emoji eklenemedi.', 'animeh' ),
				array( 'status' => 422, 'failed' => $failed )
			);
		}

		( new LogRepository() )->record( 'info', 'emoji_added', sprintf( '%d emoji eklendi', count( $added ) ) );

		return new WP_REST_Response(
			array(
				'emojis' => $added,
				'failed' => $failed,
			),
			201
		);
	}

	/**
	 * @param WP_REST_Request $request Request.
	 * @return WP_REST_Response|WP_Error
	 */
	public function rename( WP_REST_Request $request ) {
		$result = EmojiRepository::rename( (int) $request->get_param( 'id' ), (string) $request->get_param( 'name' ) );

		if ( $result instanceof WP_Error ) {
			return $result;
		}

		return new WP_REST_Response( array( 'emoji' => EmojiRepository::payload( $result ) ) );
	}

	/**
	 * @param WP_REST_Request $request Request.
	 * @return WP_REST_Response|WP_Error
	 */
	public function delete( WP_REST_Request $request ) {
		$id = (int) $request->get_param( 'id' );

		if ( ! EmojiRepository::delete( $id ) ) {
			return new WP_Error( 'animeh_emoji_missing', __( 'Emoji bulunamadı.', 'animeh' ), array( 'status' => 404 ) );
		}

		( new LogRepository() )->record( 'info', 'emoji_deleted', 'Emoji silindi: #' . $id );

		return new WP_REST_Response( array( 'deleted' => true ) );
	}

	/**
	 * PHP's two shapes for an upload field, as one list.
	 *
	 * @param mixed $field The `$_FILES` entry.
	 * @return array<int, array<string, mixed>>
	 */
	private static function uploads( $field ): array {
		if ( ! is_array( $field ) || ! isset( $field['tmp_name'] ) ) {
			return array();
		}

		if ( ! is_array( $field['tmp_name'] ) ) {
			return UPLOAD_ERR_OK === (int) ( $field['error'] ?? UPLOAD_ERR_NO_FILE ) ? array( $field ) : array();
		}

		$uploads = array();
		foreach ( array_keys( $field['tmp_name'] ) as $index ) {
			if ( UPLOAD_ERR_OK !== (int) ( $field['error'][ $index ] ?? UPLOAD_ERR_NO_FILE ) ) {
				continue;
			}

			$uploads[] = array(
				'name'     => $field['name'][ $index ] ?? 'emoji',
				'tmp_name' => $field['tmp_name'][ $index ],
			);
		}

		return $uploads;
	}
}
