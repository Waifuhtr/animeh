<?php
/**
 * MangaBaka series, turned into catalogue rows.
 *
 * MangaBaka (https://mangabaka.org) is an open manga and novel database
 * that merges AniList, MyAnimeList, MangaUpdates, Kitsu and others into one
 * record per series. It is the source the manga and novel shelves fill
 * their details from: titles in every language including Turkish, the
 * description, covers in several sizes, authors and artists, genres, status,
 * chapter count and content rating.
 *
 * Its data is CC BY-NC-SA 4.0: free with attribution for projects under its
 * incidental-revenue threshold, pay-what-you-want above it. A work filled
 * from here keeps its `mangabaka_id`, and the app shows the credit on its
 * page.
 *
 * Pure: no WordPress, no network.
 *
 * @package Animeh
 */

declare( strict_types = 1 );

namespace Animeh\Support;

/**
 * MangaBaka payloads to work rows.
 */
final class MangaBakaMapper {

	/**
	 * MangaBaka types that are the manga shelf here.
	 */
	public const MANGA_TYPES = array( 'manga', 'manhwa', 'manhua', 'oel', 'other' );

	/**
	 * Content ratings that turn the adult gate on.
	 */
	private const ADULT_RATINGS = array( 'erotica', 'pornographic' );

	/**
	 * Which shelf a MangaBaka type belongs on.
	 *
	 * @param string $type MangaBaka `type`.
	 */
	public static function kind( string $type ): string {
		return 'novel' === strtolower( trim( $type ) ) ? 'novel' : 'manga';
	}

	/**
	 * One search hit, in the shape the import screen lists.
	 *
	 * @param array<string, mixed> $series Series object.
	 * @return array<string, mixed>
	 */
	public static function hit( array $series ): array {
		$type = (string) ( $series['type'] ?? '' );

		return array(
			'id'         => (int) ( $series['id'] ?? 0 ),
			'title'      => self::title( $series ),
			'poster_url' => self::cover( $series, 'x150' ),
			'synopsis'   => mb_substr( self::plain( (string) ( $series['description'] ?? '' ) ), 0, 300 ),
			'type'       => self::format( $type ),
			'kind'       => self::kind( $type ),
			'score'      => self::score( $series['rating'] ?? null ),
			'count'      => (int) ( $series['total_chapters'] ?? 0 ),
			'year'       => (int) ( $series['year'] ?? 0 ),
			'adult'      => self::adult( (string) ( $series['content_rating'] ?? '' ) ),
		);
	}

	/**
	 * A full series, as the columns a work row has.
	 *
	 * @param array<string, mixed> $series Series object.
	 * @return array<string, mixed>
	 */
	public static function work( array $series ): array {
		$type   = (string) ( $series['type'] ?? '' );
		$titles = self::titles( $series );
		$main   = (string) ( $series['title'] ?? '' );

		// A Turkish title, when the series has an official or primary one,
		// is the one shown; the international title moves to the English
		// field so it is still searchable and still on the page.
		$turkish = $titles['tr'] ?? '';
		$title   = '' !== $turkish ? $turkish : $main;
		$english = '' !== $turkish && $turkish !== $main ? $main : ( $titles['en'] ?? '' );

		$synonyms = array_values(
			array_unique(
				array_filter(
					array_merge(
						array( (string) ( $series['romanized_title'] ?? '' ) ),
						$titles['tr_alternatives'] ?? array()
					),
					static fn ( string $value ): bool => '' !== $value && $value !== $title && $value !== $english
				)
			)
		);

		$authors = self::names( $series['authors'] ?? array() );
		$artists = array_values( array_diff( self::names( $series['artists'] ?? array() ), $authors ) );

		$source = is_array( $series['source'] ?? null ) ? $series['source'] : array();

		return array(
			'kind'           => self::kind( $type ),
			'mangabaka_id'   => (int) ( $series['id'] ?? 0 ),
			'mal_id'         => (int) ( $source['my_anime_list']['id'] ?? 0 ),
			'title'          => $title,
			'title_english'  => $english === $title ? '' : $english,
			'title_japanese' => (string) ( $series['native_title'] ?? '' ),
			'synonyms'       => $synonyms,
			'synopsis'       => self::plain( (string) ( $series['description'] ?? '' ) ),
			'poster_url'     => self::cover( $series, 'x350' ),
			'score'          => self::score( $series['rating'] ?? null ),
			'year'           => max( 0, (int) ( $series['year'] ?? 0 ) ),
			'status'         => self::status( (string) ( $series['status'] ?? '' ) ),
			'format'         => self::format( $type ),
			// Who wrote it, then who drew it when that is somebody else:
			// "Chu-Gong, DUBU".
			'author'         => implode( ', ', array_merge( $authors, $artists ) ),
			'genres'         => array_map( array( self::class, 'genre' ), self::names( $series['genres'] ?? array() ) ),
			'total_episodes' => (int) ( $series['total_chapters'] ?? 0 ),
			'adult'          => self::adult( (string) ( $series['content_rating'] ?? '' ) ),
		);
	}

	/**
	 * The title to list a hit under: Turkish when there is one.
	 *
	 * @param array<string, mixed> $series Series.
	 */
	public static function title( array $series ): string {
		$titles = self::titles( $series );

		return (string) ( $titles['tr'] ?? $series['title'] ?? '' );
	}

	/**
	 * Primary titles by language, and the Turkish alternatives.
	 *
	 * MangaBaka lists every title with its language and traits; for each
	 * language the one marked primary — or else official — wins.
	 *
	 * @param array<string, mixed> $series Series.
	 * @return array<string, mixed>
	 */
	private static function titles( array $series ): array {
		$out          = array();
		$alternatives = array();

		foreach ( (array) ( $series['titles'] ?? array() ) as $entry ) {
			if ( ! is_array( $entry ) ) {
				continue;
			}

			$language = strtolower( (string) ( $entry['language'] ?? '' ) );
			$text     = trim( (string) ( $entry['title'] ?? '' ) );
			$traits   = (array) ( $entry['traits'] ?? array() );

			if ( '' === $text || ! in_array( $language, array( 'tr', 'en' ), true ) ) {
				continue;
			}

			$primary  = ! empty( $entry['is_primary'] );
			$official = in_array( 'official', $traits, true );

			if ( $primary || ( $official && ! isset( $out[ $language ] ) ) ) {
				$out[ $language ] = $text;
			} elseif ( 'tr' === $language ) {
				$alternatives[] = $text;
			}
		}

		$out['tr_alternatives'] = array_values( array_diff( $alternatives, array( $out['tr'] ?? '' ) ) );

		return $out;
	}

	/**
	 * A cover address at one of MangaBaka's sizes, sharp on a phone.
	 *
	 * @param array<string, mixed> $series Series.
	 * @param string               $size   `x150`, `x250` or `x350`.
	 */
	public static function cover( array $series, string $size ): string {
		$cover = is_array( $series['cover'] ?? null ) ? $series['cover'] : array();

		$scaled = $cover[ $size ]['x2'] ?? $cover[ $size ]['x1'] ?? '';
		if ( is_string( $scaled ) && '' !== $scaled ) {
			return $scaled;
		}

		return (string) ( $cover['raw']['url'] ?? '' );
	}

	/**
	 * The catalogue's three statuses.
	 *
	 * @param string $status MangaBaka status.
	 */
	public static function status( string $status ): string {
		return match ( strtolower( $status ) ) {
			'releasing', 'hiatus' => 'airing',
			'completed', 'cancelled' => 'finished',
			'upcoming' => 'upcoming',
			default => '',
		};
	}

	/**
	 * The catalogue's format value for a MangaBaka type.
	 *
	 * @param string $type MangaBaka type.
	 */
	public static function format( string $type ): string {
		return match ( strtolower( $type ) ) {
			'manga' => 'Manga',
			'manhwa' => 'Manhwa',
			'manhua' => 'Manhua',
			'oel' => 'OEL',
			'novel' => 'Novel',
			default => '',
		};
	}

	/**
	 * "slice_of_life" → "Slice of Life", "sci-fi" → "Sci-Fi".
	 *
	 * @param string $genre MangaBaka genre key.
	 */
	public static function genre( string $genre ): string {
		$words = explode( ' ', str_replace( '_', ' ', strtolower( trim( $genre ) ) ) );
		$small = array( 'of', 'and', 'the' );

		foreach ( $words as $i => $word ) {
			if ( $i > 0 && in_array( $word, $small, true ) ) {
				continue;
			}
			$words[ $i ] = implode( '-', array_map( 'ucfirst', explode( '-', $word ) ) );
		}

		return implode( ' ', $words );
	}

	/**
	 * MangaBaka's 0–100 rating on the catalogue's 0–10 scale.
	 *
	 * @param mixed $rating Rating, or null.
	 */
	public static function score( $rating ): float {
		return is_numeric( $rating ) ? round( (float) $rating / 10, 2 ) : 0.0;
	}

	/**
	 * Whether the adult gate should be on.
	 *
	 * @param string $content_rating MangaBaka content rating.
	 */
	public static function adult( string $content_rating ): bool {
		return in_array( strtolower( $content_rating ), self::ADULT_RATINGS, true );
	}

	/**
	 * Description text without markup.
	 *
	 * MangaBaka descriptions carry Markdown and the odd HTML tag from the
	 * sources they were merged from; the catalogue stores plain text.
	 *
	 * @param string $text Description.
	 */
	public static function plain( string $text ): string {
		$text = preg_replace( '/<br\s*\/?>/i', "\n", $text ) ?? $text;
		$text = strip_tags( $text );
		$text = preg_replace( '/\[([^\]]+)\]\([^)]+\)/', '$1', $text ) ?? $text; // [label](link)
		$text = preg_replace( '/(\*\*|__|~~)(.+?)\1/s', '$2', $text ) ?? $text;   // **bold**
		$text = preg_replace( '/(?<!\w)[*_](.+?)[*_](?!\w)/s', '$1', $text ) ?? $text; // *italic*
		$text = html_entity_decode( $text, ENT_QUOTES | ENT_HTML5, 'UTF-8' );
		$text = preg_replace( "/\n{3,}/", "\n\n", $text ) ?? $text;

		return trim( $text );
	}

	/**
	 * Strings out of a list that may hold strings or `{name}` objects.
	 *
	 * @param mixed $list Decoded list.
	 * @return string[]
	 */
	private static function names( $list ): array {
		$names = array();

		foreach ( is_array( $list ) ? $list : array() as $entry ) {
			$name = is_array( $entry ) ? (string) ( $entry['name'] ?? '' ) : (string) $entry;
			$name = trim( $name );
			if ( '' !== $name ) {
				$names[] = $name;
			}
		}

		return array_values( array_unique( $names ) );
	}
}
