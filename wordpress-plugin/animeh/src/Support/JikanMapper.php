<?php
/**
 * MyAnimeList data, as served by jikan-edge, turned into catalogue rows.
 *
 * jikan-edge (https://github.com/LucasHenriqueDiniz/jikan-edge) is a
 * Jikan-compatible API on Cloudflare Workers: no key, camelCase fields, and
 * one envelope — `{ data, meta }` — for everything. It covers the three
 * shelves this catalogue has, which none of the other sources do: anime, manga,
 * and light novels, which MyAnimeList files under manga with a `type` of
 * "Light Novel" or "Novel".
 *
 * Pure: no WordPress, no network. The client fetches, this decides.
 *
 * @package Animeh
 */

declare( strict_types = 1 );

namespace Animeh\Support;

/**
 * Jikan payloads to work rows.
 */
final class JikanMapper {

	/**
	 * The MyAnimeList `type` values that are novels rather than manga.
	 */
	public const NOVEL_TYPES = array( 'light novel', 'novel' );

	/**
	 * Genre and rating words that mean the adult gate should be on.
	 */
	private const ADULT_GENRES = array( 'hentai', 'erotica' );

	/**
	 * Which shelf a MyAnimeList entry belongs on.
	 *
	 * @param string $endpoint `anime` or `manga` — which collection it came from.
	 * @param string $type     MyAnimeList's own type: "TV", "Manga", "Light Novel"…
	 */
	public static function kind( string $endpoint, string $type ): string {
		if ( 'anime' === $endpoint ) {
			return 'anime';
		}

		return in_array( strtolower( trim( $type ) ), self::NOVEL_TYPES, true ) ? 'novel' : 'manga';
	}

	/**
	 * One search hit, as the admin panel lists it.
	 *
	 * @param array<string, mixed> $item     Search item.
	 * @param string               $endpoint `anime` or `manga`.
	 * @return array<string, mixed>
	 */
	public static function hit( array $item, string $endpoint ): array {
		$type = (string) ( $item['type'] ?? '' );

		return array(
			'mal_id'     => (int) ( $item['malId'] ?? 0 ),
			'title'      => (string) ( $item['title'] ?? '' ),
			'poster_url' => (string) ( $item['imageUrl'] ?? '' ),
			'synopsis'   => (string) ( $item['synopsis'] ?? '' ),
			'type'       => $type,
			'kind'       => self::kind( $endpoint, $type ),
			'score'      => (float) ( $item['score'] ?? 0 ),
			// Episodes for an anime, volumes for the rest; whichever exists.
			'count'      => (int) ( $item['episodes'] ?? $item['volumes'] ?? 0 ),
		);
	}

	/**
	 * A full entry, as the columns a work row has.
	 *
	 * @param array<string, mixed> $data     The `data` object of a detail call.
	 * @param string               $endpoint `anime` or `manga`.
	 * @return array<string, mixed>
	 */
	public static function work( array $data, string $endpoint ): array {
		$type  = (string) ( $data['type'] ?? '' );
		$kind  = self::kind( $endpoint, $type );
		$anime = 'anime' === $kind;

		$genres = array_merge(
			self::names( $data['genres'] ?? array() ),
			self::names( $data['themes'] ?? array() ),
			self::names( $data['demographics'] ?? array() )
		);

		$images = is_array( $data['images'] ?? null ) ? $data['images'] : array();
		$poster = (string) ( $images['large'] ?? $data['imageUrl'] ?? '' );

		$dates = $anime ? ( $data['aired'] ?? array() ) : ( $data['published'] ?? array() );
		$year  = (int) ( $data['year'] ?? 0 );
		if ( 0 === $year && is_array( $dates ) ) {
			$year = (int) substr( (string) ( $dates['from'] ?? '' ), 0, 4 );
		}

		$rating = (string) ( $data['rating'] ?? '' );

		return array(
			'kind'             => $kind,
			'mal_id'           => (int) ( $data['malId'] ?? 0 ),
			'title'            => (string) ( $data['title'] ?? '' ),
			'title_english'    => (string) ( $data['titleEnglish'] ?? '' ),
			'title_japanese'   => (string) ( $data['titleJapanese'] ?? '' ),
			'synonyms'         => array_values( array_filter( array_map( 'strval', (array) ( $data['titleSynonyms'] ?? array() ) ) ) ),
			'synopsis'         => trim( (string) ( $data['synopsis'] ?? '' ) ),
			'poster_url'       => $poster,
			'trailer_url'      => $anime ? (string) ( $data['trailer']['url'] ?? '' ) : '',
			'score'            => round( (float) ( $data['score'] ?? 0 ), 2 ),
			'popularity'       => (int) ( $data['members'] ?? 0 ),
			'year'             => max( 0, $year ),
			'season'           => $anime ? strtolower( (string) ( $data['season'] ?? '' ) ) : '',
			'status'           => self::status( (string) ( $data['status'] ?? '' ) ),
			'format'           => self::format( $kind, $type ),
			'rating'           => $rating,
			'studio'           => $anime ? implode( ', ', self::names( $data['studios'] ?? array() ) ) : '',
			'author'           => $anime ? '' : implode( ', ', array_map( array( self::class, 'person' ), self::names( $data['authors'] ?? array() ) ) ),
			'genres'           => array_values( array_unique( $genres ) ),
			'total_episodes'   => (int) ( $anime ? ( $data['episodes'] ?? 0 ) : ( $data['chapters'] ?? 0 ) ),
			'duration_seconds' => $anime ? self::duration( (string) ( $data['duration'] ?? '' ) ) : 0,
			'adult'            => self::adult( $genres, $rating ),
		);
	}

	/**
	 * The catalogue's three statuses from MyAnimeList's six spellings.
	 *
	 * @param string $status "Finished Airing", "Publishing", "Not yet aired"…
	 */
	public static function status( string $status ): string {
		$status = strtolower( $status );

		if ( str_contains( $status, 'not yet' ) || str_contains( $status, 'upcoming' ) ) {
			return 'upcoming';
		}
		if ( str_contains( $status, 'currently' ) || 'publishing' === $status || str_contains( $status, 'airing' ) && ! str_contains( $status, 'finished' ) ) {
			return 'airing';
		}
		if ( str_contains( $status, 'finished' ) ) {
			return 'finished';
		}

		return '';
	}

	/**
	 * "24 min. per ep.", "1 hr. 55 min." → seconds.
	 *
	 * @param string $duration MyAnimeList's duration string.
	 */
	public static function duration( string $duration ): int {
		$seconds = 0;

		if ( 1 === preg_match( '/(\d+)\s*hr/i', $duration, $hours ) ) {
			$seconds += (int) $hours[1] * 3600;
		}
		if ( 1 === preg_match( '/(\d+)\s*min/i', $duration, $minutes ) ) {
			$seconds += (int) $minutes[1] * 60;
		}
		if ( 1 === preg_match( '/(\d+)\s*sec/i', $duration, $secs ) ) {
			$seconds += (int) $secs[1];
		}

		return $seconds;
	}

	/**
	 * The value the catalogue's format column uses, by shelf.
	 *
	 * @param string $kind Work kind.
	 * @param string $type MyAnimeList type.
	 */
	public static function format( string $kind, string $type ): string {
		$type = trim( $type );

		if ( 'anime' === $kind ) {
			$known = array(
				'tv'      => 'TV',
				'movie'   => 'Movie',
				'ova'     => 'OVA',
				'ona'     => 'ONA',
				'special' => 'Special',
			);
			return $known[ strtolower( $type ) ] ?? $type;
		}

		if ( 'novel' === $kind ) {
			return 'light novel' === strtolower( $type ) ? 'Light Novel' : 'Novel';
		}

		$known = array(
			'manga'    => 'Manga',
			'manhwa'   => 'Manhwa',
			'manhua'   => 'Manhua',
			'doujinshi' => 'Doujinshi',
			'one-shot' => 'One-shot',
		);

		return $known[ strtolower( $type ) ] ?? $type;
	}

	/**
	 * Whether the adult gate should be on.
	 *
	 * @param string[] $genres Genre names.
	 * @param string   $rating Anime rating, empty for print.
	 */
	public static function adult( array $genres, string $rating ): bool {
		foreach ( $genres as $genre ) {
			if ( in_array( strtolower( $genre ), self::ADULT_GENRES, true ) ) {
				return true;
			}
		}

		return str_starts_with( strtolower( trim( $rating ) ), 'rx' );
	}

	/**
	 * "Maruyama, Kugane" → "Kugane Maruyama": MyAnimeList stores family name
	 * first with a comma, which reads as a list of two people on a card.
	 *
	 * @param string $name As stored.
	 */
	public static function person( string $name ): string {
		$parts = array_map( 'trim', explode( ',', $name, 2 ) );

		return 2 === count( $parts ) && '' !== $parts[1] ? $parts[1] . ' ' . $parts[0] : $name;
	}

	/**
	 * The `name` of every object in a list.
	 *
	 * @param mixed $list Decoded list.
	 * @return string[]
	 */
	private static function names( $list ): array {
		if ( ! is_array( $list ) ) {
			return array();
		}

		$names = array();
		foreach ( $list as $entry ) {
			if ( is_array( $entry ) && '' !== (string) ( $entry['name'] ?? '' ) ) {
				$names[] = (string) $entry['name'];
			}
		}

		return $names;
	}
}
