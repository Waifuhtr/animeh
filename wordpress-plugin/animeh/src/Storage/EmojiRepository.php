<?php
/**
 * Custom emojis: the files and the list.
 *
 * Stored like the avatar frames, in a plugin-owned directory under uploads,
 * for the same reason: an emoji's address is written into chat lines and
 * reviews that outlive any signed link, and the uploads directory is public
 * and permanent. A phone keeps each one on disk after the first sight of it.
 *
 * @package Animeh
 */

declare( strict_types = 1 );

namespace Animeh\Storage;

use Animeh\Support\EmojiName;
use Animeh\Support\FrameFile;
use WP_Error;

/**
 * Reads and writes the emoji list.
 */
final class EmojiRepository {

	private const DIRECTORY = 'animeh-emojis';

	/** Bumped on every change, so the app knows its copy of the list is old. */
	public const VERSION_OPTION = 'animeh_emoji_version';

	/** Large enough for a few seconds of animation at chat size. */
	public const MAX_BYTES = 512 * 1024;

	/** Drawn at 20–48dp; anything past this is wasted bytes on every phone. */
	public const MAX_SIDE = 512;

	public const MIN_SIDE = 16;

	public static function directory(): string {
		$uploads = wp_get_upload_dir();
		return trailingslashit( $uploads['basedir'] ) . self::DIRECTORY;
	}

	public static function directory_url(): string {
		$uploads = wp_get_upload_dir();
		return trailingslashit( $uploads['baseurl'] ) . self::DIRECTORY;
	}

	/**
	 * Create the directory and stop it being browsable or executable.
	 */
	public static function ensure_directory(): bool {
		$dir = self::directory();
		if ( ! wp_mkdir_p( $dir ) ) {
			return false;
		}

		$index = trailingslashit( $dir ) . 'index.php';
		if ( ! file_exists( $index ) ) {
			file_put_contents( $index, "<?php\n// Silence is golden.\n" ); // phpcs:ignore WordPress.WP.AlternativeFunctions
		}

		$htaccess = trailingslashit( $dir ) . '.htaccess';
		if ( ! file_exists( $htaccess ) ) {
			$rules = "Options -Indexes\n"
				. "<FilesMatch \"\\.(php|phtml|php[0-9]|phar)$\">\n"
				. "  Require all denied\n"
				. "</FilesMatch>\n";
			file_put_contents( $htaccess, $rules ); // phpcs:ignore WordPress.WP.AlternativeFunctions
		}

		return true;
	}

	/**
	 * Store an uploaded emoji and add it to the list.
	 *
	 * @param string $tmp_path Temporary path of the upload.
	 * @param string $filename Original name; the shortcode comes from it when none is given.
	 * @param string $name     Shortcode asked for, or empty.
	 * @return array<string, mixed>|WP_Error The stored row, or an error.
	 */
	public static function store( string $tmp_path, string $filename, string $name = '' ) {
		global $wpdb;

		if ( ! is_readable( $tmp_path ) ) {
			return new WP_Error( 'animeh_emoji_unreadable', __( 'Yüklenen dosya okunamadı.', 'animeh' ), array( 'status' => 400 ) );
		}

		$size = filesize( $tmp_path );
		if ( false === $size || $size <= 0 ) {
			return new WP_Error( 'animeh_emoji_empty', __( 'Yüklenen dosya boş.', 'animeh' ), array( 'status' => 400 ) );
		}
		if ( $size > self::MAX_BYTES ) {
			return new WP_Error( 'animeh_emoji_too_large', __( 'Emoji en fazla 512 KB olabilir.', 'animeh' ), array( 'status' => 413 ) );
		}

		$bytes = file_get_contents( $tmp_path ); // phpcs:ignore WordPress.WP.AlternativeFunctions
		if ( false === $bytes ) {
			return new WP_Error( 'animeh_emoji_unreadable', __( 'Yüklenen dosya okunamadı.', 'animeh' ), array( 'status' => 400 ) );
		}

		$info = FrameFile::inspect( $bytes );
		if ( null === $info ) {
			return new WP_Error( 'animeh_emoji_format', __( 'Emoji PNG, GIF veya WebP olmalı (hareketli de olabilir).', 'animeh' ), array( 'status' => 415 ) );
		}

		$width  = (int) $info['width'];
		$height = (int) $info['height'];
		if ( max( $width, $height ) > self::MAX_SIDE || min( $width, $height ) < self::MIN_SIDE ) {
			return new WP_Error(
				'animeh_emoji_shape',
				sprintf(
					/* translators: 1: width, 2: height, 3: min, 4: max */
					__( 'Emoji %3$d ile %4$d piksel arasında olmalı; bu dosya %1$d×%2$d.', 'animeh' ),
					$width,
					$height,
					self::MIN_SIDE,
					self::MAX_SIDE
				),
				array( 'status' => 422 )
			);
		}

		$shortcode = EmojiName::normalise( '' !== trim( $name ) ? $name : $filename );
		if ( '' === $shortcode ) {
			return new WP_Error( 'animeh_emoji_name', __( 'Emoji adı en az 2 harf olmalı (a-z, 0-9, _).', 'animeh' ), array( 'status' => 422 ) );
		}
		if ( null !== self::by_name( $shortcode ) ) {
			return new WP_Error(
				'animeh_emoji_taken',
				/* translators: %s: shortcode */
				sprintf( __( ':%s: adı zaten kullanılıyor.', 'animeh' ), $shortcode ),
				array( 'status' => 409 )
			);
		}

		if ( ! self::ensure_directory() ) {
			return new WP_Error( 'animeh_emoji_directory', __( 'Emoji klasörü oluşturulamadı.', 'animeh' ), array( 'status' => 500 ) );
		}

		$hash      = hash( 'sha256', $bytes );
		$extension = 'gif' === $info['format'] ? 'gif' : ( 'webp' === $info['format'] ? 'webp' : 'png' );
		$stored    = $shortcode . '-' . substr( $hash, 0, 8 ) . '.' . $extension;

		$written = file_put_contents( trailingslashit( self::directory() ) . $stored, $bytes ); // phpcs:ignore WordPress.WP.AlternativeFunctions
		if ( false === $written ) {
			return new WP_Error( 'animeh_emoji_write', __( 'Emoji kaydedilemedi.', 'animeh' ), array( 'status' => 500 ) );
		}

		$row = array(
			'name'          => $shortcode,
			'relative_path' => $stored,
			'format'        => (string) $info['format'],
			'animated'      => (bool) $info['animated'] ? 1 : 0,
			'width'         => $width,
			'height'        => $height,
			'size_bytes'    => (int) $size,
			'sort_order'    => self::next_order(),
			'created_at'    => current_time( 'mysql', true ),
		);

		$inserted = $wpdb->insert( CatalogSchema::emojis(), $row ); // phpcs:ignore WordPress.DB.DirectDatabaseQuery
		if ( false === $inserted ) {
			@unlink( trailingslashit( self::directory() ) . $stored ); // phpcs:ignore WordPress.PHP.NoSilencedErrors, WordPress.WP.AlternativeFunctions
			return new WP_Error( 'animeh_emoji_insert', __( 'Emoji kaydedilemedi.', 'animeh' ), array( 'status' => 500 ) );
		}

		$row['id'] = (int) $wpdb->insert_id;
		self::bump();

		return $row;
	}

	/**
	 * Every emoji, in the order they were added.
	 *
	 * @return array<int, array<string, mixed>>
	 */
	public static function all(): array {
		global $wpdb;

		$rows = $wpdb->get_results( // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.DirectDatabaseQuery
			'SELECT * FROM ' . CatalogSchema::emojis() . ' ORDER BY sort_order ASC, id ASC',
			ARRAY_A
		);

		return is_array( $rows ) ? $rows : array();
	}

	/**
	 * @param int $id Emoji.
	 * @return array<string, mixed>|null
	 */
	public static function find( int $id ): ?array {
		global $wpdb;

		$row = $wpdb->get_row(
			$wpdb->prepare( 'SELECT * FROM ' . CatalogSchema::emojis() . ' WHERE id = %d', $id ), // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.DirectDatabaseQuery
			ARRAY_A
		);

		return is_array( $row ) ? $row : null;
	}

	/**
	 * @param string $name Shortcode.
	 * @return array<string, mixed>|null
	 */
	public static function by_name( string $name ): ?array {
		global $wpdb;

		$row = $wpdb->get_row(
			$wpdb->prepare( 'SELECT * FROM ' . CatalogSchema::emojis() . ' WHERE name = %s', $name ), // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.DirectDatabaseQuery
			ARRAY_A
		);

		return is_array( $row ) ? $row : null;
	}

	/**
	 * Rename an emoji.
	 *
	 * Text already written with the old name keeps it, and shows it as plain
	 * text from now on — the same as an emoji that was deleted.
	 *
	 * @param int    $id   Emoji.
	 * @param string $name New shortcode.
	 * @return array<string, mixed>|WP_Error
	 */
	public static function rename( int $id, string $name ) {
		global $wpdb;

		$emoji = self::find( $id );
		if ( null === $emoji ) {
			return new WP_Error( 'animeh_emoji_missing', __( 'Emoji bulunamadı.', 'animeh' ), array( 'status' => 404 ) );
		}

		$shortcode = EmojiName::normalise( $name );
		if ( '' === $shortcode ) {
			return new WP_Error( 'animeh_emoji_name', __( 'Emoji adı en az 2 harf olmalı (a-z, 0-9, _).', 'animeh' ), array( 'status' => 422 ) );
		}

		$taken = self::by_name( $shortcode );
		if ( null !== $taken && (int) $taken['id'] !== $id ) {
			return new WP_Error(
				'animeh_emoji_taken',
				/* translators: %s: shortcode */
				sprintf( __( ':%s: adı zaten kullanılıyor.', 'animeh' ), $shortcode ),
				array( 'status' => 409 )
			);
		}

		$wpdb->update( CatalogSchema::emojis(), array( 'name' => $shortcode ), array( 'id' => $id ) ); // phpcs:ignore WordPress.DB.DirectDatabaseQuery
		self::bump();

		$emoji['name'] = $shortcode;

		return $emoji;
	}

	/**
	 * Remove an emoji and its file.
	 *
	 * @param int $id Emoji.
	 */
	public static function delete( int $id ): bool {
		global $wpdb;

		$emoji = self::find( $id );
		if ( null === $emoji ) {
			return false;
		}

		$wpdb->delete( CatalogSchema::emojis(), array( 'id' => $id ) ); // phpcs:ignore WordPress.DB.DirectDatabaseQuery

		$path = trailingslashit( self::directory() ) . (string) $emoji['relative_path'];
		if ( '' !== (string) $emoji['relative_path'] && file_exists( $path ) ) {
			@unlink( $path ); // phpcs:ignore WordPress.PHP.NoSilencedErrors, WordPress.WP.AlternativeFunctions
		}

		self::bump();

		return true;
	}

	/**
	 * The shape an emoji takes on the wire.
	 *
	 * @param array<string, mixed> $emoji Row.
	 * @return array<string, mixed>
	 */
	public static function payload( array $emoji ): array {
		return array(
			'id'       => (int) $emoji['id'],
			'name'     => (string) $emoji['name'],
			'url'      => self::url( $emoji ),
			'animated' => (bool) $emoji['animated'],
			'width'    => (int) ( $emoji['width'] ?? 0 ),
			'height'   => (int) ( $emoji['height'] ?? 0 ),
		);
	}

	/**
	 * @param array<string, mixed> $emoji Row.
	 */
	public static function url( array $emoji ): string {
		$path = (string) ( $emoji['relative_path'] ?? '' );

		return '' === $path ? '' : trailingslashit( self::directory_url() ) . $path;
	}

	/** Which revision of the list this is. */
	public static function version(): int {
		return (int) get_option( self::VERSION_OPTION, 1 );
	}

	private static function bump(): void {
		update_option( self::VERSION_OPTION, self::version() + 1, false );
	}

	private static function next_order(): int {
		global $wpdb;

		return 1 + (int) $wpdb->get_var( 'SELECT MAX(sort_order) FROM ' . CatalogSchema::emojis() ); // phpcs:ignore WordPress.DB.PreparedSQL.NotPrepared, WordPress.DB.DirectDatabaseQuery
	}
}
