<?php
/**
 * Novels: reading a chapter, and writing one.
 *
 * Built on the manga's design rather than beside it: a novel is a work with
 * `kind = novel` and a chapter is one of its episodes, so browsing, the
 * library, history, "continue", points and standings needed nothing new.
 * What is new is that a chapter is text — stored in `chapter_texts`, in the
 * small format {@see NovelText} describes — and that its pictures live in our
 * bucket as `sources` rows of kind `image`.
 *
 * EPUB and PDF are taken apart on the phone, not here. The app turns a book
 * into chapters of text with `file:` picture references and sends each
 * chapter with its pictures attached; this side stores the pictures, rewrites
 * the references and saves the text. A PHP PDF parser is a large dependency
 * for something the device can do with a library built for it, and doing it
 * there means the result is shown — and editable — before anything is sent.
 *
 * Imported chapters arrive unpublished unless the request says otherwise, so
 * they can be read through and corrected before anyone else sees them.
 *
 * @package Animeh
 */

declare( strict_types = 1 );

namespace Animeh\Rest;

use Animeh\Storage\B2Client;
use Animeh\Storage\CatalogRepository;
use Animeh\Storage\CatalogSchema;
use Animeh\Storage\NovelRepository;
use Animeh\Storage\StorageSettings;
use Animeh\Storage\UserDataRepository;
use Animeh\Support\ChapterNumber;
use Animeh\Support\NovelText;
use Animeh\Support\PageOrder;
use Animeh\Support\StorageKey;
use WP_Error;
use WP_REST_Request;
use WP_REST_Response;
use WP_REST_Server;

/**
 * The novel endpoints.
 */
final class NovelController {

	/**
	 * Largest picture one upload may carry.
	 */
	private const MAX_IMAGE_BYTES = 10485760;

	/**
	 * Most pictures one request may store.
	 */
	private const MAX_IMAGES = 200;

	/**
	 * Register the routes.
	 */
	public function register_routes(): void {
		$namespace = FontsController::NAMESPACE;
		$signed_in = array( AuthController::class, 'require_login' );
		$moderate  = array( Permissions::class, 'require_moderate' );
		$id_arg    = array( 'id' => array( 'type' => 'integer', 'sanitize_callback' => 'absint' ) );

		// Reading needs an account, as playing and manga reading do.
		register_rest_route(
			$namespace,
			'/chapters/(?P<id>\d+)/text',
			array(
				'methods'             => WP_REST_Server::READABLE,
				'callback'            => array( $this, 'read' ),
				'permission_callback' => $signed_in,
				'args'                => $id_arg,
			)
		);

		register_rest_route(
			$namespace,
			'/admin/novel/works/(?P<id>\d+)/chapters',
			array(
				array(
					'methods'             => WP_REST_Server::READABLE,
					'callback'            => array( $this, 'admin_chapters' ),
					'permission_callback' => $moderate,
					'args'                => $id_arg,
				),
				array(
					'methods'             => WP_REST_Server::CREATABLE,
					'callback'            => array( $this, 'save_chapter' ),
					'permission_callback' => $moderate,
					'args'                => $id_arg + array(
						'number'     => array( 'type' => 'number', 'required' => true ),
						'chapter_id' => array( 'type' => 'integer', 'default' => 0, 'sanitize_callback' => 'absint' ),
						'title'      => array( 'type' => 'string', 'default' => '', 'sanitize_callback' => 'sanitize_text_field' ),
						// Raw: the text is cleaned by NovelText, which keeps
						// line breaks — sanitize_text_field would flatten a
						// chapter into one paragraph.
						'body'       => array( 'type' => 'string', 'default' => '' ),
						// Off by default: an import is read through first.
						'published'  => array( 'type' => 'boolean', 'default' => false ),
						'source'     => array( 'type' => 'string', 'default' => 'text', 'enum' => array( 'text', 'txt', 'epub', 'pdf' ) ),
					),
				),
			)
		);

		register_rest_route(
			$namespace,
			'/admin/novel/chapters/(?P<id>\d+)',
			array(
				array(
					'methods'             => WP_REST_Server::READABLE,
					'callback'            => array( $this, 'admin_chapter' ),
					'permission_callback' => $moderate,
					'args'                => $id_arg,
				),
				array(
					// Publishing on its own, without resending the text.
					'methods'             => WP_REST_Server::EDITABLE,
					'callback'            => array( $this, 'set_published' ),
					'permission_callback' => $moderate,
					'args'                => $id_arg + array(
						'published' => array( 'type' => 'boolean', 'required' => true ),
					),
				),
				array(
					'methods'             => WP_REST_Server::DELETABLE,
					'callback'            => array( $this, 'delete_chapter' ),
					'permission_callback' => $moderate,
					'args'                => $id_arg,
				),
			)
		);

		// One picture, from the editor. Answers with the reference to put in
		// the text.
		register_rest_route(
			$namespace,
			'/admin/novel/chapters/(?P<id>\d+)/images',
			array(
				'methods'             => WP_REST_Server::CREATABLE,
				'callback'            => array( $this, 'upload_image' ),
				'permission_callback' => $moderate,
				'args'                => $id_arg,
			)
		);
	}

	/* ── Reading ─────────────────────────────────────────────────────── */

	/**
	 * One chapter's text, with an address for every picture in it.
	 *
	 * @param WP_REST_Request $request Request.
	 * @return WP_REST_Response|WP_Error
	 */
	public function read( WP_REST_Request $request ) {
		$repo    = new CatalogRepository();
		$chapter = $repo->episode( (int) $request->get_param( 'id' ) );
		$work    = null !== $chapter ? $repo->work( (int) $chapter['work_id'] ) : null;

		if ( null === $chapter || null === $work || CatalogSchema::KIND_NOVEL !== (string) $work['kind'] ) {
			return self::missing();
		}

		// An unpublished chapter is a draft: only the people who can edit it
		// may read it, which is also how they proof-read an import.
		$visible = ! empty( $chapter['published'] ) && ! empty( $work['published'] );
		if ( ! $visible && ! Permissions::current_user_can_moderate() ) {
			return self::missing();
		}

		$novels = new NovelRepository();
		$text   = $novels->text( (int) $chapter['id'] );
		$body   = null !== $text ? (string) $text['body'] : '';

		$next     = $repo->adjacent_episode( $chapter, 1 );
		$previous = $repo->adjacent_episode( $chapter, -1 );
		$progress = ( new UserDataRepository() )->progress( get_current_user_id(), (int) $chapter['id'] );

		return new WP_REST_Response(
			array(
				'chapter'    => self::chapter_payload( $chapter, null !== $text ? (int) $text['word_count'] : 0 ),
				'work'       => CatalogController::work_payload( $work ),
				'body'       => $body,
				// An object even when empty: `[]` is not a map to the app.
				'images'     => (object) self::image_map( $body, (int) $work['id'] ),
				'next'       => null !== $next ? CatalogController::episode_payload( $next ) : null,
				'previous'   => null !== $previous ? CatalogController::episode_payload( $previous ) : null,
				'progress'   => null !== $progress
					? array(
						'position'  => (int) $progress['position_seconds'],
						'total'     => (int) $progress['duration_seconds'],
						'completed' => (bool) $progress['completed'],
					)
					: null,
			)
		);
	}

	/* ── Writing ─────────────────────────────────────────────────────── */

	/**
	 * Every chapter of a novel, drafts included, for the panel.
	 *
	 * @param WP_REST_Request $request Request.
	 * @return WP_REST_Response|WP_Error
	 */
	public function admin_chapters( WP_REST_Request $request ) {
		$repo = new CatalogRepository();
		$work = $repo->work( (int) $request->get_param( 'id' ) );

		if ( null === $work ) {
			return new WP_Error( 'animeh_work_missing', __( 'Roman bulunamadı.', 'animeh' ), array( 'status' => 404 ) );
		}

		$chapters = $repo->episodes( (int) $work['id'], 0, true );
		$counts   = ( new NovelRepository() )->word_counts( array_column( $chapters, 'id' ) );

		$items = array();
		foreach ( $chapters as $chapter ) {
			$items[] = self::chapter_payload( $chapter, $counts[ (int) $chapter['id'] ] ?? 0 );
		}

		return new WP_REST_Response(
			array(
				'work'  => CatalogController::work_payload( $work ),
				'items' => $items,
			)
		);
	}

	/**
	 * One chapter with its text as stored, for the editor.
	 *
	 * @param WP_REST_Request $request Request.
	 * @return WP_REST_Response|WP_Error
	 */
	public function admin_chapter( WP_REST_Request $request ) {
		$repo    = new CatalogRepository();
		$chapter = $repo->episode( (int) $request->get_param( 'id' ) );

		if ( null === $chapter ) {
			return self::missing();
		}

		$text = ( new NovelRepository() )->text( (int) $chapter['id'] );
		$body = null !== $text ? (string) $text['body'] : '';

		return new WP_REST_Response(
			array(
				'chapter' => self::chapter_payload( $chapter, null !== $text ? (int) $text['word_count'] : 0 ),
				'body'    => $body,
				'images'  => (object) self::image_map( $body, (int) $chapter['work_id'] ),
				'source'  => null !== $text ? (string) $text['source'] : '',
			)
		);
	}

	/**
	 * Create or replace a chapter: number, title, text and its pictures.
	 *
	 * Takes JSON from the editor and multipart from an import. In the second
	 * case every `![…](file:<name>)` in the text names a file sent alongside;
	 * each one is stored and the reference becomes `img:<id>`.
	 *
	 * @param WP_REST_Request $request Request.
	 * @return WP_REST_Response|WP_Error
	 */
	public function save_chapter( WP_REST_Request $request ) {
		$repo = new CatalogRepository();
		$work = $repo->work( (int) $request->get_param( 'id' ) );

		if ( null === $work ) {
			return new WP_Error( 'animeh_work_missing', __( 'Roman bulunamadı.', 'animeh' ), array( 'status' => 404 ) );
		}

		if ( CatalogSchema::KIND_NOVEL !== (string) $work['kind'] ) {
			return new WP_Error( 'animeh_not_novel', __( 'Bu eser bir roman değil.', 'animeh' ), array( 'status' => 400 ) );
		}

		$number = ChapterNumber::parse( $request->get_param( 'number' ) );
		if ( $number <= 0 ) {
			return new WP_Error( 'animeh_chapter_number', __( 'Bölüm numarası gerekli.', 'animeh' ), array( 'status' => 400 ) );
		}

		$body = NovelText::clean( (string) $request->get_param( 'body' ) );
		if ( strlen( $body ) > NovelText::MAX_BYTES ) {
			return new WP_Error(
				'animeh_chapter_too_long',
				__( 'Bölüm metni 2 MB sınırını aşıyor. Bölümü ikiye ayır.', 'animeh' ),
				array( 'status' => 413 )
			);
		}

		// Checked before anything is written, so a refused import does not
		// leave an empty chapter behind.
		if ( array() !== NovelText::file_names( $body ) && ! StorageSettings::load()->is_configured() ) {
			return new WP_Error(
				'animeh_storage_unset',
				__( 'Önce depolama ayarlarını yap: görseller kendi kovamıza yükleniyor.', 'animeh' ),
				array( 'status' => 400 )
			);
		}

		$was_published = false;

		$chapter_id = (int) $request->get_param( 'chapter_id' );
		if ( $chapter_id > 0 ) {
			$existing = $repo->episode( $chapter_id );
			if ( null === $existing || (int) $existing['work_id'] !== (int) $work['id'] ) {
				return self::missing();
			}
		} else {
			// The same number is the same chapter: an import run twice
			// replaces what the first one wrote instead of doubling it.
			$chapter_id = self::chapter_by_number( (int) $work['id'], $number );
		}

		if ( $chapter_id > 0 ) {
			$was_published = ! empty( $repo->episode( $chapter_id )['published'] ?? 0 );
		}

		$data = array(
			'season_number' => 1,
			'number'        => $number,
			'title'         => (string) $request->get_param( 'title' ),
			'thumbnail_url' => (string) $work['poster_url'],
			'published'     => $request->get_param( 'published' ) ? 1 : 0,
		);

		if ( $chapter_id <= 0 ) {
			$data['published_at'] = current_time( 'mysql', true );
		}

		$saved = $repo->save_episode( (int) $work['id'], $data, $chapter_id );
		if ( $saved instanceof WP_Error ) {
			return $saved;
		}

		$saved = (int) $saved;

		// Pictures sent with the text are stored first, so the references in
		// the text can be rewritten to what they became.
		$failed = array();
		$wanted = NovelText::file_names( $body );

		if ( array() !== $wanted ) {
			$stored = $this->store_uploads( $request, $work, $saved, $number, $wanted );

			if ( $stored instanceof WP_Error ) {
				return $stored;
			}

			$body   = NovelText::clean( NovelText::replace_files( $body, $stored['ids'] ) );
			$failed = $stored['failed'];
		}

		$words   = ( new NovelRepository() )->save_text( $saved, (int) $work['id'], $body, (string) $request->get_param( 'source' ) );
		$chapter = $repo->episode( $saved );

		if ( $request->get_param( 'published' ) && ! $was_published && null !== $chapter ) {
			( new AdminController() )->announce_episode( $repo, $chapter );
		}

		return new WP_REST_Response(
			array(
				'chapter' => null !== $chapter ? self::chapter_payload( $chapter, $words ) : null,
				'failed'  => $failed,
			),
			$chapter_id > 0 ? 200 : 201
		);
	}

	/**
	 * Publish or hide a chapter.
	 *
	 * @param WP_REST_Request $request Request.
	 * @return WP_REST_Response|WP_Error
	 */
	public function set_published( WP_REST_Request $request ) {
		$repo    = new CatalogRepository();
		$chapter = $repo->episode( (int) $request->get_param( 'id' ) );

		if ( null === $chapter ) {
			return self::missing();
		}

		$published = (bool) $request->get_param( 'published' );
		$data      = array( 'published' => $published ? 1 : 0 );

		// The date a chapter went out is the date it was published, not the
		// date its draft was imported — "new chapters" is ordered by it.
		if ( $published && empty( $chapter['published'] ) ) {
			$data['published_at'] = current_time( 'mysql', true );
		}

		$saved = $repo->save_episode( (int) $chapter['work_id'], $data, (int) $chapter['id'] );
		if ( $saved instanceof WP_Error ) {
			return $saved;
		}

		$fresh = $repo->episode( (int) $chapter['id'] );

		// Followers hear about it when it goes out, as with an anime episode —
		// on the transition only, so saving a published chapter again does
		// not ring the bell a second time.
		if ( $published && empty( $chapter['published'] ) && null !== $fresh ) {
			( new AdminController() )->announce_episode( $repo, $fresh );
		}
		$text  = ( new NovelRepository() )->text( (int) $chapter['id'] );

		return new WP_REST_Response(
			array( 'chapter' => self::chapter_payload( $fresh ?? $chapter, null !== $text ? (int) $text['word_count'] : 0 ) )
		);
	}

	/**
	 * Remove a chapter, its text and its picture rows.
	 *
	 * @param WP_REST_Request $request Request.
	 * @return WP_REST_Response|WP_Error
	 */
	public function delete_chapter( WP_REST_Request $request ) {
		$repo    = new CatalogRepository();
		$chapter = $repo->episode( (int) $request->get_param( 'id' ) );

		if ( null === $chapter ) {
			return self::missing();
		}

		( new NovelRepository() )->delete( (int) $chapter['id'] );
		$repo->delete_episode( (int) $chapter['id'] );

		return new WP_REST_Response( array( 'deleted' => true ) );
	}

	/**
	 * Store one picture from the editor.
	 *
	 * @param WP_REST_Request $request Request.
	 * @return WP_REST_Response|WP_Error
	 */
	public function upload_image( WP_REST_Request $request ) {
		$repo    = new CatalogRepository();
		$chapter = $repo->episode( (int) $request->get_param( 'id' ) );
		$work    = null !== $chapter ? $repo->work( (int) $chapter['work_id'] ) : null;

		if ( null === $chapter || null === $work ) {
			return self::missing();
		}

		$uploads = self::uploads( $request->get_file_params() );
		if ( array() === $uploads ) {
			return new WP_Error( 'animeh_no_image', __( 'Görsel bulunamadı.', 'animeh' ), array( 'status' => 400 ) );
		}

		$name   = (string) array_key_first( $uploads );
		$stored = $this->store_uploads(
			$request,
			$work,
			(int) $chapter['id'],
			ChapterNumber::parse( $chapter['number'] ?? 1 ),
			array( $name )
		);

		if ( $stored instanceof WP_Error ) {
			return $stored;
		}

		if ( ! isset( $stored['ids'][ $name ] ) ) {
			return new WP_Error(
				'animeh_image_failed',
				(string) ( $stored['failed'][0]['message'] ?? __( 'Görsel yüklenemedi.', 'animeh' ) ),
				array( 'status' => 502 )
			);
		}

		$id     = (int) $stored['ids'][ $name ];
		$images = self::image_map( '![](img:' . $id . ')', (int) $work['id'] );

		return new WP_REST_Response(
			array(
				'id'    => $id,
				'ref'   => '![](img:' . $id . ')',
				'image' => $images[ (string) $id ] ?? null,
			),
			201
		);
	}

	/* ── Helpers ─────────────────────────────────────────────────────── */

	/**
	 * Store the uploaded files the text names.
	 *
	 * @param WP_REST_Request      $request Request.
	 * @param array<string, mixed> $work    Novel.
	 * @param int                  $chapter Chapter id.
	 * @param float                $number  Chapter number.
	 * @param string[]             $wanted  File names to store.
	 * @return array{ids: array<string, int>, failed: array<int, array<string, string>>}|WP_Error
	 */
	private function store_uploads( WP_REST_Request $request, array $work, int $chapter, float $number, array $wanted ) {
		$settings = StorageSettings::load();
		if ( ! $settings->is_configured() ) {
			return new WP_Error(
				'animeh_storage_unset',
				__( 'Önce depolama ayarlarını yap: görseller kendi kovamıza yükleniyor.', 'animeh' ),
				array( 'status' => 400 )
			);
		}

		$uploads = self::uploads( $request->get_file_params() );

		if ( count( $uploads ) > self::MAX_IMAGES ) {
			return new WP_Error(
				'animeh_too_many_images',
				sprintf(
					/* translators: %d: image limit */
					__( 'Tek seferde en fazla %d görsel gönderilebilir.', 'animeh' ),
					self::MAX_IMAGES
				),
				array( 'status' => 400 )
			);
		}

		$client = new B2Client( $settings );
		$repo   = new CatalogRepository();
		$now    = current_time( 'mysql', true );
		$ids    = array();
		$failed = array();

		foreach ( $wanted as $name ) {
			if ( ! isset( $uploads[ $name ] ) ) {
				$failed[] = array( 'name' => $name, 'message' => __( 'Dosya gönderilmedi.', 'animeh' ) );
				continue;
			}

			$body = $uploads[ $name ];

			// The bytes decide, as on every other upload: a script renamed to
			// .jpg is not a picture.
			$mime = self::image_mime( $body );
			if ( '' === $mime ) {
				$failed[] = array( 'name' => $name, 'message' => __( 'Görsel biçimi tanınmadı.', 'animeh' ) );
				continue;
			}

			$key = StorageKey::novel_image( (string) $work['slug'], $number, wp_generate_password( 10, false, false ), $name );
			$put = $client->put_object( $key, $body, $mime );

			if ( $put instanceof WP_Error ) {
				$failed[] = array( 'name' => $name, 'message' => $put->get_error_message() );
				continue;
			}

			$size = function_exists( 'getimagesizefromstring' ) ? @getimagesizefromstring( $body ) : false; // phpcs:ignore WordPress.PHP.NoSilencedErrors

			$id = $repo->save_source(
				array(
					'episode_id'  => $chapter,
					'work_id'     => (int) $work['id'],
					'kind'        => 'image',
					'label'       => $name,
					'storage_key' => $key,
					'mime'        => $mime,
					'height'      => is_array( $size ) ? min( 65535, (int) $size[1] ) : 0,
					'size_bytes'  => strlen( $body ),
					'created_at'  => $now,
				)
			);

			if ( is_int( $id ) && $id > 0 ) {
				$ids[ $name ] = $id;
			} else {
				$failed[] = array( 'name' => $name, 'message' => __( 'Görsel kaydedilemedi.', 'animeh' ) );
			}
		}

		return array( 'ids' => $ids, 'failed' => $failed );
	}

	/**
	 * Uploaded files by name, read into memory.
	 *
	 * @param array<string, mixed> $files `$_FILES`.
	 * @return array<string, string>
	 */
	private static function uploads( array $files ): array {
		$named = array();

		foreach ( $files as $field ) {
			if ( ! is_array( $field ) || ! isset( $field['tmp_name'] ) ) {
				continue;
			}

			$names = (array) $field['name'];
			$tmps  = (array) $field['tmp_name'];
			$errs  = (array) ( $field['error'] ?? array() );

			foreach ( $tmps as $index => $tmp ) {
				if ( UPLOAD_ERR_OK !== (int) ( $errs[ $index ] ?? UPLOAD_ERR_NO_FILE ) ) {
					continue;
				}

				$tmp  = (string) $tmp;
				$name = sanitize_file_name( (string) ( $names[ $index ] ?? '' ) );

				if ( '' === $name || ! PageOrder::is_image( $name ) || '' === $tmp || ! is_readable( $tmp ) ) {
					continue;
				}
				if ( ! is_uploaded_file( $tmp ) && ! defined( 'ANIMEH_TESTING' ) ) {
					continue;
				}
				if ( filesize( $tmp ) > self::MAX_IMAGE_BYTES ) {
					continue;
				}

				$body = file_get_contents( $tmp ); // phpcs:ignore WordPress.WP.AlternativeFunctions
				if ( is_string( $body ) && '' !== $body ) {
					$named[ $name ] = $body;
				}
			}
		}

		return $named;
	}

	/**
	 * The picture type from its first bytes, or empty for anything else.
	 *
	 * @param string $body File contents.
	 */
	private static function image_mime( string $body ): string {
		if ( 0 === strncmp( $body, "\xFF\xD8\xFF", 3 ) ) {
			return 'image/jpeg';
		}
		if ( 0 === strncmp( $body, "\x89PNG", 4 ) ) {
			return 'image/png';
		}
		if ( 0 === strncmp( $body, 'GIF8', 4 ) ) {
			return 'image/gif';
		}
		if ( 0 === strncmp( $body, 'RIFF', 4 ) && 'WEBP' === substr( $body, 8, 4 ) ) {
			return 'image/webp';
		}

		return '';
	}

	/**
	 * An address, and its alternatives, for every picture the text uses.
	 *
	 * Keyed by the id as a string, because that is how the app looks it up
	 * from the `img:<id>` it finds in the text.
	 *
	 * @param string $body    Chapter text.
	 * @param int    $work_id Novel.
	 * @return array<string, array<string, mixed>>
	 */
	private static function image_map( string $body, int $work_id ): array {
		$ids = NovelText::image_ids( $body );
		if ( array() === $ids ) {
			return array();
		}

		$settings = StorageSettings::load();
		$client   = '' !== $settings->bucket && '' !== $settings->key_id ? new B2Client( $settings ) : null;
		$map      = array();

		foreach ( ( new NovelRepository() )->images( $ids, $work_id ) as $id => $row ) {
			$key  = (string) $row['storage_key'];
			$urls = array();

			if ( '' !== $key && null !== $client ) {
				if ( $settings->public_bucket ) {
					$friendly = $settings->friendly_url( $key );
					if ( '' !== $friendly ) {
						$urls[] = $friendly;
					}
					$urls[] = $settings->s3_url( $key );
				} else {
					$urls[] = $client->presign_get( $key );
				}
			}

			if ( '' !== (string) $row['external_url'] ) {
				$urls[] = (string) $row['external_url'];
			}

			$urls = array_values( array_unique( array_filter( $urls ) ) );

			$map[ (string) $id ] = array(
				'url'           => $urls[0] ?? '',
				'fallback_urls' => array_values( array_slice( $urls, 1 ) ),
				'height'        => (int) $row['height'],
				'mime'          => (string) $row['mime'],
			);
		}

		return $map;
	}

	/**
	 * A chapter as the app sees it: the episode payload, plus its length in
	 * words.
	 *
	 * @param array<string, mixed> $chapter Episode row.
	 * @param int                  $words   Word count.
	 * @return array<string, mixed>
	 */
	private static function chapter_payload( array $chapter, int $words ): array {
		$payload               = CatalogController::episode_payload( $chapter );
		$payload['word_count'] = $words;
		$payload['work_kind']  = CatalogSchema::KIND_NOVEL;

		return $payload;
	}

	/**
	 * A chapter of this novel with this number, if there is one.
	 *
	 * @param int   $work_id Novel.
	 * @param float $number  Chapter number.
	 */
	private static function chapter_by_number( int $work_id, float $number ): int {
		global $wpdb;

		return (int) $wpdb->get_var(
			$wpdb->prepare( // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.DirectDatabaseQuery
				'SELECT id FROM ' . CatalogSchema::episodes() . ' WHERE work_id = %d AND season_number = 1 AND number = %f LIMIT 1',
				$work_id,
				$number
			)
		);
	}

	/**
	 * The one "not found" every reader and editor path answers with.
	 */
	private static function missing(): WP_Error {
		return new WP_Error( 'animeh_chapter_missing', __( 'Bölüm bulunamadı.', 'animeh' ), array( 'status' => 404 ) );
	}
}
