<?php
/**
 * The text of a novel chapter, and the small format it is written in.
 *
 * A chapter is stored as plain text with a handful of marks — the least that
 * a novel actually needs and that someone can still type on a phone:
 *
 *     # Başlık              a heading (##, ### for smaller ones)
 *     boş satır             a new paragraph
 *     ***  ya da  ---       a scene break
 *     > alıntı              a quotation
 *     **kalın**, *eğik*     emphasis
 *     ![açıklama](img:42)   a picture, on its own line
 *
 * Not HTML, on purpose. HTML is what an EPUB is made of and what a stored
 * chapter must never be: the reader would then have to sanitise it, the
 * editor would have to show tags to someone fixing a typo, and every import
 * would carry its publisher's stylesheet along. The app parses these marks
 * itself and draws them natively.
 *
 * A picture is `img:<source id>` once it is stored. During an import it is
 * `file:<name>`, naming a file sent in the same request; the server uploads
 * the file and rewrites the reference — see {@see self::replace_files()}.
 *
 * Pure: no WordPress.
 *
 * @package Animeh
 */

declare( strict_types = 1 );

namespace Animeh\Support;

/**
 * Helpers for chapter text.
 */
final class NovelText {

	/**
	 * Most a chapter may hold, in bytes. Two megabytes is several novels.
	 */
	public const MAX_BYTES = 2097152;

	/**
	 * Words read per minute, for the reading-time estimate.
	 *
	 * On the slow side of average for reading on a phone: the estimate is
	 * also what completion is measured against, and a quick reader passes a
	 * slow estimate's seventy percent comfortably, while the reverse would
	 * stop an ordinary reader from ever finishing a chapter.
	 */
	public const WORDS_PER_MINUTE = 200;

	/**
	 * Shortest reading time a chapter is given, in seconds.
	 */
	public const MIN_READING_SECONDS = 30;

	/**
	 * A picture reference: `![alt](img:12)` or `![alt](file:name.jpg)`.
	 */
	private const IMAGE = '/!\[([^\]\n]*)\]\((img|file):([^)\s]+)\)/u';

	/**
	 * Tidy text before it is stored.
	 *
	 * Line endings made uniform, control characters removed, trailing space
	 * dropped and runs of blank lines collapsed to one — the text an import
	 * produces is full of all four, and none of them mean anything.
	 *
	 * @param string $text Raw text.
	 */
	public static function clean( string $text ): string {
		$text = str_replace( array( "\r\n", "\r" ), "\n", $text );

		// Invalid UTF-8 would make every later step fail quietly.
		if ( ! mb_check_encoding( $text, 'UTF-8' ) ) {
			$text = mb_convert_encoding( $text, 'UTF-8', 'UTF-8, Windows-1254, ISO-8859-9' );
		}

		// Everything below a space except newline and tab, plus the BOM.
		$text = preg_replace( '/[\x00-\x08\x0B\x0C\x0E-\x1F\x7F]|\x{FEFF}/u', '', $text ) ?? '';
		$text = preg_replace( '/[ \t]+$/m', '', $text ) ?? '';
		$text = preg_replace( "/\n{3,}/", "\n\n", $text ) ?? '';

		return trim( $text );
	}

	/**
	 * Words in the chapter, marks and pictures not counted.
	 *
	 * @param string $text Chapter text.
	 */
	public static function word_count( string $text ): int {
		$plain = preg_replace( self::IMAGE, ' ', $text ) ?? '';
		$plain = preg_replace( '/^\s*(#{1,3}|>)\s*/m', '', $plain ) ?? '';
		$plain = preg_replace( '/^\s*(\*{3,}|-{3,})\s*$/m', ' ', $plain ) ?? '';
		$plain = str_replace( array( '**', '*', '_' ), ' ', $plain );

		$words = preg_split( '/\s+/u', trim( $plain ), -1, PREG_SPLIT_NO_EMPTY );

		return is_array( $words ) ? count( $words ) : 0;
	}

	/**
	 * How long the chapter takes to read, in seconds.
	 *
	 * This is the chapter's `duration_seconds`: the reader reports how far
	 * through it is as a share of this, and the usual seventy-percent rule
	 * decides when it is finished.
	 *
	 * @param int $words  Word count.
	 * @param int $images Pictures, each worth a few seconds of looking.
	 */
	public static function reading_seconds( int $words, int $images = 0 ): int {
		$seconds = (int) ceil( $words * 60 / self::WORDS_PER_MINUTE ) + 5 * max( 0, $images );

		return max( self::MIN_READING_SECONDS, $seconds );
	}

	/**
	 * Every picture's source id, in order of appearance.
	 *
	 * @param string $text Chapter text.
	 * @return int[]
	 */
	public static function image_ids( string $text ): array {
		if ( ! preg_match_all( self::IMAGE, $text, $matches, PREG_SET_ORDER ) ) {
			return array();
		}

		$ids = array();
		foreach ( $matches as $match ) {
			if ( 'img' === $match[2] && ctype_digit( $match[3] ) ) {
				$ids[] = (int) $match[3];
			}
		}

		return array_values( array_unique( $ids ) );
	}

	/**
	 * Every `file:` name, in order of appearance.
	 *
	 * @param string $text Chapter text.
	 * @return string[]
	 */
	public static function file_names( string $text ): array {
		if ( ! preg_match_all( self::IMAGE, $text, $matches, PREG_SET_ORDER ) ) {
			return array();
		}

		$names = array();
		foreach ( $matches as $match ) {
			if ( 'file' === $match[2] ) {
				$names[] = rawurldecode( $match[3] );
			}
		}

		return array_values( array_unique( $names ) );
	}

	/**
	 * Turn `file:` references into `img:` ones.
	 *
	 * A reference to a file that was not stored — missing from the request,
	 * or refused — is removed rather than left pointing at nothing.
	 *
	 * @param string             $text Chapter text.
	 * @param array<string, int> $ids  File name to source id.
	 */
	public static function replace_files( string $text, array $ids ): string {
		return preg_replace_callback(
			self::IMAGE,
			static function ( array $match ) use ( $ids ): string {
				if ( 'file' !== $match[2] ) {
					return $match[0];
				}

				$name = rawurldecode( $match[3] );

				return isset( $ids[ $name ] ) ? '![' . $match[1] . '](img:' . $ids[ $name ] . ')' : '';
			},
			$text
		) ?? $text;
	}

	/**
	 * A short plain-text excerpt, for a chapter list.
	 *
	 * @param string $text   Chapter text.
	 * @param int    $length Characters.
	 */
	public static function excerpt( string $text, int $length = 160 ): string {
		$plain = preg_replace( self::IMAGE, '', $text ) ?? '';
		$plain = preg_replace( '/^\s*(#{1,3}|>)\s*/m', '', $plain ) ?? '';
		$plain = preg_replace( '/^\s*(\*{3,}|-{3,})\s*$/m', '', $plain ) ?? '';
		$plain = str_replace( array( '**', '*' ), '', $plain );
		$plain = trim( preg_replace( '/\s+/u', ' ', $plain ) ?? '' );

		if ( mb_strlen( $plain ) <= $length ) {
			return $plain;
		}

		return rtrim( mb_substr( $plain, 0, $length ) ) . '…';
	}
}
