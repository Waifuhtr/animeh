<?php
/**
 * The Entegrasyonlar screen: metadata keys and the client's address.
 *
 * Server-rendered rather than another JavaScript root, unlike the other admin
 * screens. What lives here is four text fields and a save button, and the
 * value of the panel elsewhere — live results, uploads, progress — buys
 * nothing for a form. It also means these settings stay reachable if the
 * bundled panel assets are ever missing from a deployment, which is exactly
 * the situation in which someone needs to check an API key.
 *
 * @package Animeh
 */

declare( strict_types = 1 );

namespace Animeh\Admin;

use Animeh\Rest\AppLinks;
use Animeh\Rest\AppPage;
use Animeh\Storage\AdSettings;
use Animeh\Storage\AppUpdateSettings;
use Animeh\Rest\AuthController;
use Animeh\Rest\Permissions;
use Animeh\Rest\WebSite;
use Animeh\Storage\FirebaseClient;
use Animeh\Storage\TenraiClient;
use Animeh\Storage\TmdbClient;
use WP_Error;

/**
 * Renders and saves the integration settings.
 */
final class IntegrationsPage {

	/**
	 * Nonce action for the form.
	 */
	private const NONCE = 'animeh_integrations';

	/**
	 * Handle the POST, then draw the screen.
	 */
	public static function render(): void {
		if ( ! Permissions::current_user_can_manage() ) {
			wp_die( esc_html__( 'Bu sayfaya erişim yetkin yok.', 'animeh' ) );
		}

		$notices  = self::maybe_save();
		$tenrai   = TenraiClient::public_settings();
		$tmdb     = TmdbClient::public_settings();
		$firebase = FirebaseClient::public_settings();
		$base    = (string) get_option( AuthController::PUBLIC_BASE_OPTION, '' );
		$default = trailingslashit( rest_url( \Animeh\Rest\FontsController::NAMESPACE ) );
		?>
		<div class="wrap animeh-admin">
			<h1><?php esc_html_e( 'Entegrasyonlar', 'animeh' ); ?></h1>
			<p class="animeh-admin__lede">
				<?php esc_html_e( 'Metadata sağlayıcılarının anahtarları ve uygulamanın bağlandığı sunucu adresi. Anahtarlar şifrelenerek saklanır ve hiçbir zaman uygulamaya gönderilmez; TMDB ve Tenrai isteklerini her zaman bu sunucu yapar.', 'animeh' ); ?>
			</p>

			<?php foreach ( $notices as $notice ) : ?>
				<div class="notice notice-<?php echo esc_attr( $notice['type'] ); ?>">
					<p><?php echo esc_html( $notice['text'] ); ?></p>
				</div>
			<?php endforeach; ?>

			<form method="post">
				<?php wp_nonce_field( self::NONCE ); ?>

				<h2><?php esc_html_e( 'TMDB', 'animeh' ); ?></h2>
				<p class="description">
					<?php esc_html_e( 'Afişler, arka plan görselleri, bölüm kareleri ve Türkçe özetler için. Anahtarı themoviedb.org hesabının Ayarlar → API bölümünden alırsın; hem v3 API anahtarı hem v4 okuma jetonu çalışır.', 'animeh' ); ?>
				</p>
				<table class="form-table" role="presentation">
					<tr>
						<th scope="row"><label for="animeh-tmdb-key"><?php esc_html_e( 'API anahtarı', 'animeh' ); ?></label></th>
						<td>
							<input type="password" id="animeh-tmdb-key" name="tmdb_key" class="regular-text"
								autocomplete="off" placeholder="<?php echo esc_attr( $tmdb['has_key'] ? (string) $tmdb['key_masked'] : '' ); ?>">
							<p class="description">
								<?php echo $tmdb['has_key']
									? esc_html__( 'Kayıtlı. Değiştirmek için yenisini yaz, dokunmamak için boş bırak.', 'animeh' )
									: esc_html__( 'Henüz girilmedi.', 'animeh' ); ?>
							</p>
						</td>
					</tr>
					<tr>
						<th scope="row"><label for="animeh-tmdb-language"><?php esc_html_e( 'Dil', 'animeh' ); ?></label></th>
						<td>
							<input type="text" id="animeh-tmdb-language" name="tmdb_language" class="regular-text"
								value="<?php echo esc_attr( (string) $tmdb['language'] ); ?>">
							<p class="description"><?php esc_html_e( 'Özetlerin ve bölüm adlarının hangi dilde isteneceği. Örnek: tr-TR', 'animeh' ); ?></p>
						</td>
					</tr>
					<tr>
						<th scope="row"><?php esc_html_e( 'Durum', 'animeh' ); ?></th>
						<td>
							<label>
								<input type="checkbox" name="tmdb_enabled" value="1" <?php checked( (bool) $tmdb['enabled'] ); ?>>
								<?php esc_html_e( 'TMDB entegrasyonu açık', 'animeh' ); ?>
							</label>
						</td>
					</tr>
				</table>

				<h2><?php esc_html_e( 'Tenrai', 'animeh' ); ?></h2>
				<p class="description">
					<?php esc_html_e( 'Anime meta verisi: sezonlar, bölüm numaraları, dolgu bölümler.', 'animeh' ); ?>
				</p>
				<table class="form-table" role="presentation">
					<tr>
						<th scope="row"><label for="animeh-tenrai-base"><?php esc_html_e( 'API adresi', 'animeh' ); ?></label></th>
						<td>
							<input type="url" id="animeh-tenrai-base" name="tenrai_base" class="regular-text"
								value="<?php echo esc_attr( (string) $tenrai['base'] ); ?>">
						</td>
					</tr>
					<tr>
						<th scope="row"><label for="animeh-tenrai-key"><?php esc_html_e( 'API anahtarı', 'animeh' ); ?></label></th>
						<td>
							<input type="password" id="animeh-tenrai-key" name="tenrai_key" class="regular-text"
								autocomplete="off" placeholder="<?php echo esc_attr( $tenrai['has_key'] ? (string) $tenrai['key_masked'] : '' ); ?>">
							<p class="description">
								<?php echo $tenrai['has_key']
									? esc_html__( 'Kayıtlı. Değiştirmek için yenisini yaz, dokunmamak için boş bırak.', 'animeh' )
									: esc_html__( 'Gerekmiyorsa boş bırakabilirsin.', 'animeh' ); ?>
							</p>
						</td>
					</tr>
					<tr>
						<th scope="row"><?php esc_html_e( 'Durum', 'animeh' ); ?></th>
						<td>
							<label>
								<input type="checkbox" name="tenrai_enabled" value="1" <?php checked( (bool) $tenrai['enabled'] ); ?>>
								<?php esc_html_e( 'Tenrai entegrasyonu açık', 'animeh' ); ?>
							</label>
						</td>
					</tr>
				</table>

				<h2><?php esc_html_e( 'Firebase (birlikte izleme ve bildirimler)', 'animeh' ); ?></h2>
				<p class="description">
					<?php esc_html_e( 'Birlikte izleme odalarının anlık verisi ve bildirimler Firebase üzerinden geçer. Alttaki beş alanı Firebase konsolundaki Android uygulamanın ayarlarından alırsın; servis hesabı JSON dosyası ise Proje ayarları → Servis hesapları bölümünden indirilir ve yalnızca bildirim göndermek için kullanılır, hiçbir zaman uygulamaya gönderilmez.', 'animeh' ); ?>
				</p>
				<table class="form-table" role="presentation">
					<tr>
						<th scope="row"><label for="animeh-fb-database"><?php esc_html_e( 'Realtime Database adresi', 'animeh' ); ?></label></th>
						<td>
							<input type="url" id="animeh-fb-database" name="firebase_database_url" class="large-text"
								value="<?php echo esc_attr( (string) $firebase['database_url'] ); ?>"
								placeholder="https://proje-adi-default-rtdb.europe-west1.firebasedatabase.app">
						</td>
					</tr>
					<tr>
						<th scope="row"><label for="animeh-fb-project"><?php esc_html_e( 'Proje kimliği', 'animeh' ); ?></label></th>
						<td>
							<input type="text" id="animeh-fb-project" name="firebase_project_id" class="regular-text"
								value="<?php echo esc_attr( (string) $firebase['project_id'] ); ?>">
						</td>
					</tr>
					<tr>
						<th scope="row"><label for="animeh-fb-api"><?php esc_html_e( 'Web API anahtarı', 'animeh' ); ?></label></th>
						<td>
							<input type="text" id="animeh-fb-api" name="firebase_api_key" class="regular-text"
								value="<?php echo esc_attr( (string) $firebase['api_key'] ); ?>">
						</td>
					</tr>
					<tr>
						<th scope="row"><label for="animeh-fb-app"><?php esc_html_e( 'Uygulama kimliği', 'animeh' ); ?></label></th>
						<td>
							<input type="text" id="animeh-fb-app" name="firebase_app_id" class="regular-text"
								value="<?php echo esc_attr( (string) $firebase['app_id'] ); ?>"
								placeholder="1:123456789:android:abc123">
						</td>
					</tr>
					<tr>
						<th scope="row"><label for="animeh-fb-sender"><?php esc_html_e( 'Gönderen kimliği', 'animeh' ); ?></label></th>
						<td>
							<input type="text" id="animeh-fb-sender" name="firebase_sender_id" class="regular-text"
								value="<?php echo esc_attr( (string) $firebase['sender_id'] ); ?>">
						</td>
					</tr>
					<tr>
						<th scope="row"><label for="animeh-fb-account"><?php esc_html_e( 'Servis hesabı JSON', 'animeh' ); ?></label></th>
						<td>
							<textarea id="animeh-fb-account" name="firebase_service_account" class="large-text code" rows="4"
								placeholder="<?php echo esc_attr( $firebase['has_account'] ? (string) $firebase['account_email'] : '{ &quot;type&quot;: &quot;service_account&quot;, … }' ); ?>"></textarea>
							<p class="description">
								<?php echo $firebase['has_account']
									? esc_html__( 'Kayıtlı. Değiştirmek için yeni dosyanın tamamını yapıştır, dokunmamak için boş bırak.', 'animeh' )
									: esc_html__( 'Bildirim göndermek için gerekli. Boş bırakırsan odalar çalışır ama davet bildirimi gitmez.', 'animeh' ); ?>
							</p>
						</td>
					</tr>
					<tr>
						<th scope="row"><?php esc_html_e( 'Durum', 'animeh' ); ?></th>
						<td>
							<label>
								<input type="checkbox" name="firebase_enabled" value="1" <?php checked( (bool) $firebase['enabled'] ); ?>>
								<?php esc_html_e( 'Birlikte izleme açık', 'animeh' ); ?>
							</label>
							<p class="description">
								<?php echo $firebase['ready']
									? esc_html__( 'Bildirimler gönderilebilir durumda.', 'animeh' )
									: esc_html__( 'Bildirimler için servis hesabı gerekiyor.', 'animeh' ); ?>
							</p>
						</td>
					</tr>
					<tr>
						<th scope="row"><?php esc_html_e( 'Oda kuralları', 'animeh' ); ?></th>
						<td>
							<label>
								<input type="checkbox" name="firebase_push_rules" value="1">
								<?php esc_html_e( 'Kaydederken oda kurallarını Firebase\'e yükle', 'animeh' ); ?>
							</label>
							<p class="description">
								<?php esc_html_e( 'Birlikte izlemedeki tepkiler, ortak reklam arası ve "Hazır mısın?" geri sayımı yeni kurallar ister. İşaretleyip kaydedersen servis hesabıyla Realtime Database kuralları güncellenir (mevcut kuralların yerine geçer). İstersen aynı kuralları docs/07-firebase-kurulumu.md içinden elle de yapıştırabilirsin.', 'animeh' ); ?>
							</p>
						</td>
					</tr>
				</table>

				<?php $update = AppUpdateSettings::load(); ?>
				<h2><?php esc_html_e( 'Uygulama güncellemesi', 'animeh' ); ?></h2>
				<p class="description">
					<?php esc_html_e( 'Yeni bir APK yayınladığında sürümünü ve indirme bağlantısını buraya yaz. Bu sürümden eski uygulamalarda kapatılamayan bir güncelleme ekranı çıkar; "Güncelle" bu bağlantıyı açar ve kullanıcı yeni sürümü eskisinin üstüne kurar. Güncelleyen kullanıcıya bir kez teşekkür mesajı gösterilir.', 'animeh' ); ?>
				</p>
				<table class="form-table" role="presentation">
					<tr>
						<th scope="row"><?php esc_html_e( 'Durum', 'animeh' ); ?></th>
						<td>
							<label>
								<input type="checkbox" name="update_enabled" value="1" <?php checked( $update['enabled'] ); ?>>
								<?php esc_html_e( 'Eski sürümleri güncellemeye zorla', 'animeh' ); ?>
							</label>
						</td>
					</tr>
					<tr>
						<th scope="row"><label for="animeh-update-version"><?php esc_html_e( 'En yeni sürüm', 'animeh' ); ?></label></th>
						<td>
							<input type="text" id="animeh-update-version" name="update_version" class="regular-text"
								value="<?php echo esc_attr( $update['version'] ); ?>" placeholder="0.6.7">
							<p class="description"><?php esc_html_e( 'Uygulamanın Ayarlar ekranında görünen sürüm numarası, örneğin 0.6.7.', 'animeh' ); ?></p>
						</td>
					</tr>
					<tr>
						<th scope="row"><label for="animeh-update-url"><?php esc_html_e( 'İndirme bağlantısı', 'animeh' ); ?></label></th>
						<td>
							<input type="url" id="animeh-update-url" name="update_url" class="large-text"
								value="<?php echo esc_attr( $update['url'] ); ?>" placeholder="https://…/animeh-0.6.7.apk">
							<p class="description"><?php esc_html_e( 'APK dosyasının ya da indirme sayfasının adresi. Yeni APK aynı imzayla derlenmiş olmalı, yoksa eskisinin üstüne kurulmaz.', 'animeh' ); ?></p>
						</td>
					</tr>
					<tr>
						<th scope="row"><label for="animeh-update-notes"><?php esc_html_e( 'Yenilikler', 'animeh' ); ?></label></th>
						<td>
							<textarea id="animeh-update-notes" name="update_notes" class="large-text" rows="4"><?php echo esc_textarea( $update['notes'] ); ?></textarea>
							<p class="description"><?php esc_html_e( 'Güncelleme ekranında ve teşekkür mesajında gösterilir. Her satır bir madde olur.', 'animeh' ); ?></p>
						</td>
					</tr>
					<tr>
						<th scope="row"><label for="animeh-update-help"><?php esc_html_e( 'Nasıl güncellenir', 'animeh' ); ?></label></th>
						<td>
							<textarea id="animeh-update-help" name="update_help" class="large-text" rows="5"><?php echo esc_textarea( $update['help'] ); ?></textarea>
							<p class="description"><?php esc_html_e( '"Güncelle" düğmesinin yanında gösterilen yardım yazısı. Boş bırakırsan varsayılan adımlar kullanılır.', 'animeh' ); ?></p>
						</td>
					</tr>
				</table>

				<h2><?php esc_html_e( 'Uygulama sunucusu', 'animeh' ); ?></h2>
				<p class="description">
					<?php esc_html_e( 'Uygulamanın bağlanacağı adres. Boş bırakırsan bu sitenin kendi adresi kullanılır. Siteyi taşırken buraya yeni adresi yazarsan, uygulamalar bir sonraki açılışta kendiliğinden oraya geçer — bu yüzden yeni adresi eski site hâlâ ayaktayken yazman gerekir.', 'animeh' ); ?>
				</p>
				<table class="form-table" role="presentation">
					<tr>
						<th scope="row"><label for="animeh-api-base"><?php esc_html_e( 'Sunucu adresi', 'animeh' ); ?></label></th>
						<td>
							<input type="url" id="animeh-api-base" name="api_base" class="large-text"
								value="<?php echo esc_attr( $base ); ?>" placeholder="<?php echo esc_attr( $default ); ?>">
							<p class="description">
								<?php
								printf(
									/* translators: %s: the site's own REST address. */
									esc_html__( 'Şu an kullanılan: %s', 'animeh' ),
									'<code>' . esc_html( AuthController::public_base() ) . '</code>'
								);
								?>
							</p>
						</td>
					</tr>
					<tr>
						<th scope="row"><?php esc_html_e( 'Kayıt', 'animeh' ); ?></th>
						<td>
							<label>
								<input type="checkbox" name="registration_open" value="1"
									<?php checked( (bool) get_option( AuthController::REGISTRATION_OPTION, true ) ); ?>>
								<?php esc_html_e( 'Uygulamadan yeni hesap açılabilsin', 'animeh' ); ?>
							</label>
						</td>
					</tr>
					<tr>
						<th scope="row"><?php esc_html_e( 'E-posta doğrulaması', 'animeh' ); ?></th>
						<td>
							<label>
								<input type="checkbox" name="email_verification" value="1"
									<?php checked( \Animeh\Storage\EmailVerification::enabled() ); ?>>
								<?php esc_html_e( 'Yeni hesaplar e-postalarına gelen 6 haneli kodla doğrulansın', 'animeh' ); ?>
							</label>
							<p class="description">
								<?php
								printf(
									/* translators: %d: days. */
									esc_html__( 'Doğrulanmayan hesap giriş yapamaz ve %d gün sonra kendiliğinden silinir. Yöneticiler ve moderatörler muaftır; bu özellikten önce açılmış hesaplar doğrulanmış sayılır.', 'animeh' ),
									(int) \Animeh\Storage\EmailVerification::GRACE_DAYS
								);
								?>
							</p>
						</td>
					</tr>
					<tr>
						<th scope="row"><label for="animeh-mail-from"><?php esc_html_e( 'Gönderen adres', 'animeh' ); ?></label></th>
						<td>
							<input type="email" id="animeh-mail-from" name="mail_from" class="regular-text"
								value="<?php echo esc_attr( (string) get_option( \Animeh\Storage\Mailer::FROM_OPTION, '' ) ); ?>"
								placeholder="<?php echo esc_attr( \Animeh\Storage\Mailer::default_from() ); ?>">
							<p class="description">
								<?php
								echo esc_html(
									\Animeh\Storage\Mailer::php_mail_available()
										? __( 'Boş bırakırsan yer tutucudaki adres kullanılır.', 'animeh' )
										: __( 'Boş bırakırsan yer tutucudaki adres kullanılır. Bu sunucuda PHP mail() kapalı; e-postalar sunucunun kendi posta sunucusu (localhost:25) üzerinden gönderiliyor.', 'animeh' )
								);
								?>
							</p>
							<p>
								<button type="submit" name="mail_test" value="1" class="button">
									<?php esc_html_e( 'Kendime test e-postası gönder', 'animeh' ); ?>
								</button>
							</p>
						</td>
					</tr>
				</table>

				<h2><?php esc_html_e( 'Web sitesi', 'animeh' ); ?></h2>
				<p class="description">
					<?php esc_html_e( 'API\'yi kullanan ayrı web sitesi (KuroBox). Uygulamayı etkilemez: uygulama tarayıcı olmadığı için CORS kurallarına tabi değildir.', 'animeh' ); ?>
				</p>
				<table class="form-table" role="presentation">
					<tr>
						<th scope="row"><label for="animeh-web-url"><?php esc_html_e( 'Web sitesi adresi', 'animeh' ); ?></label></th>
						<td>
							<input type="url" id="animeh-web-url" name="web_url" class="regular-text"
								value="<?php echo esc_attr( WebSite::url() ); ?>"
								placeholder="<?php echo esc_attr( WebSite::DEFAULT_URL ); ?>">
							<p class="description">
								<?php esc_html_e( '`X-Animeh-Client: web` başlığıyla gelen isteklerde şifre sıfırlama e-postasındaki bağlantı (/sifre-sifirla?key=…&login=…) ve oda davet bağlantısı (/oda/KOD) bu adrese gider. Boş bırakırsan hep bu sunucunun adresi kullanılır.', 'animeh' ); ?>
							</p>
						</td>
					</tr>
					<tr>
						<th scope="row"><label for="animeh-web-origins"><?php esc_html_e( 'İzinli alan adları (CORS)', 'animeh' ); ?></label></th>
						<td>
							<textarea id="animeh-web-origins" name="web_origins" rows="5" class="large-text code"><?php echo esc_textarea( implode( "\n", WebSite::origins() ) ); ?></textarea>
							<p class="description">
								<?php esc_html_e( 'Satır başına bir köken (https://alan.adi, yol yok). Ana bilgisayar adında * kullanılabilir: https://*.kurobox.pages.dev. Bu sitenin kendi adresi her zaman izinlidir. Listeyi tamamen boşaltırsan eski davranışa dönülür: her köken yansıtılır.', 'animeh' ); ?>
							</p>
						</td>
					</tr>
					<tr>
						<th scope="row"><label for="animeh-web-proxy-key"><?php esc_html_e( 'Vekil anahtarı', 'animeh' ); ?></label></th>
						<td>
							<input type="password" id="animeh-web-proxy-key" name="web_proxy_key" class="regular-text" autocomplete="new-password"
								placeholder="<?php echo esc_attr( WebSite::has_proxy_key() ? __( 'Kayıtlı — değiştirmek için yeni anahtar gir', 'animeh' ) : __( 'Tanımlı değil', 'animeh' ) ); ?>">
							<p>
								<button type="submit" name="web_proxy_generate" value="1" class="button"><?php esc_html_e( 'Yeni anahtar üret', 'animeh' ); ?></button>
								<?php if ( WebSite::has_proxy_key() ) : ?>
									<label style="margin-left:1em">
										<input type="checkbox" name="web_proxy_remove" value="1">
										<?php esc_html_e( 'Anahtarı kaldır', 'animeh' ); ?>
									</label>
								<?php endif; ?>
							</p>
							<p class="description">
								<?php esc_html_e( 'Giriş ve kayıt denemeleri IP başına sınırlıdır. Web sitesi istekleri Cloudflare üzerinden (Pages Function) iletirse, istek Cloudflare ağından gelip X-Animeh-Proxy-Key başlığı bu anahtarla eşleştiğinde ziyaretçinin CF-Connecting-IP adresi sayılır. Anahtarın yalnız özeti saklanır; üretilen anahtar bir kez gösterilir. Boş bırakırsan kayıtlı anahtar korunur.', 'animeh' ); ?>
							</p>
						</td>
					</tr>
				</table>

				<h2><?php esc_html_e( 'Uygulama bağlantıları', 'animeh' ); ?></h2>
				<p class="description">
					<?php esc_html_e( 'Oda davet bağlantısının tarayıcı yerine doğrudan uygulamada açılması için. Android 12 ve sonrasında bir bağlantının uygulamaya ait olduğu kanıtlanmadıkça sistem onu sessizce tarayıcıya gönderir; kanıt da APK\'yı imzalayan sertifikanın SHA-256 parmak izidir.', 'animeh' ); ?>
				</p>
				<p class="description">
					<?php esc_html_e( 'Parmak izini şu komutla alırsın:', 'animeh' ); ?>
					<code>keytool -printcert -jarfile animeh.apk</code>
					<?php esc_html_e( '— çıktıdaki SHA-256 satırını olduğu gibi aşağıya yapıştır. Birden fazla imza kullanıyorsan her birini ayrı satıra yaz.', 'animeh' ); ?>
				</p>
				<table class="form-table" role="presentation">
					<tr>
						<th scope="row"><label for="animeh-fingerprints"><?php esc_html_e( 'İmza parmak izi', 'animeh' ); ?></label></th>
						<td>
							<textarea id="animeh-fingerprints" name="app_fingerprints" class="large-text code" rows="3"
								placeholder="AB:CD:EF:…"><?php echo esc_textarea( implode( "\n", AppLinks::fingerprints() ) ); ?></textarea>
							<p class="description">
								<?php
								if ( array() === AppLinks::fingerprints() ) {
									esc_html_e( 'Boş. Davet bağlantısı önce bir web sayfası açar, oradaki düğme uygulamaya geçirir.', 'animeh' );
								} else {
									printf(
										/* translators: %s: the assetlinks.json address. */
										esc_html__( 'Yayınlanıyor: %s — Android bu dosyayı okuyup bağlantıyı doğrudan uygulamaya verir. Uygulamayı yeniden kurduğunda doğrulama tekrar yapılır.', 'animeh' ),
										'<code>' . esc_html( home_url( '/.well-known/assetlinks.json' ) ) . '</code>'
									);
								}
								?>
							</p>
						</td>
					</tr>
				</table>

				<h2><?php esc_html_e( 'Uygulama tanıtım sayfası', 'animeh' ); ?></h2>
				<p class="description">
					<?php
					printf(
						/* translators: %s: the page's address. */
						esc_html__( 'Uygulamayı dışarıdan bakan birine anlatan genel sayfa: reklam ağının doğrulama ekibi, ya da kurmadan önce ne olduğuna bakan biri. Adresi %s. İngilizce yayınlanıyor — sitenin diline çevrilmiyor, çünkü tam olarak Türkçe bilmeyen bir okuyucu için var.', 'animeh' ),
						'<code>' . esc_html( AppPage::page_url() ) . '</code>'
					);
					?>
				</p>
				<?php $app_page = AppPage::settings(); ?>
				<table class="form-table" role="presentation">
					<tr>
						<th scope="row"><?php esc_html_e( 'Yayın', 'animeh' ); ?></th>
						<td>
							<label>
								<input type="checkbox" name="app_page_enabled" value="1" <?php checked( $app_page['enabled'] ); ?>>
								<?php esc_html_e( 'Sayfa yayında olsun', 'animeh' ); ?>
							</label>
							<p class="description">
								<?php esc_html_e( 'Kapalıyken adres 404 veriyor. Hazır olmayan bir sayfanın bulunabilmesindense bulunamaması yeğ.', 'animeh' ); ?>
							</p>
							<?php if ( $app_page['enabled'] && ! AppPage::rule_live() ) : ?>
								<p class="description" style="color:#b32d2e">
									<?php
									printf(
										/* translators: 1: the settings page name, 2: the address that works without rewrite rules. */
										esc_html__( 'Sayfa açık ama WordPress bu adresi yönlendirmiyor. Neredeyse her zaman kalıcı bağlantıların yenilenmesi gerekiyor demek: Ayarlar → %1$s ekranını açıp hiçbir şey değiştirmeden Kaydet\'e bas. Düz bağlantı kullanıyorsan yönlendirme hiç çalışmaz; o durumda sayfa yalnızca şu adreste açılır: %2$s', 'animeh' ),
										esc_html__( 'Kalıcı Bağlantılar', 'animeh' ),
										'<code>' . esc_html( AppPage::fallback_url() ) . '</code>'
									);
									?>
								</p>
							<?php elseif ( $app_page['enabled'] ) : ?>
								<p class="description" style="color:#00713a">
									<?php
									printf(
										/* translators: %s: the page address. */
										esc_html__( 'Yayında ve yönlendirme çalışıyor: %s', 'animeh' ),
										'<code>' . esc_html( AppPage::page_url() ) . '</code>'
									);
									?>
								</p>
							<?php endif; ?>
						</td>
					</tr>
					<tr>
						<th scope="row"><label for="animeh-app-publisher"><?php esc_html_e( 'Yayıncı adı', 'animeh' ); ?></label></th>
						<td>
							<input type="text" id="animeh-app-publisher" name="app_page_publisher" class="regular-text"
								value="<?php echo esc_attr( $app_page['publisher'] ); ?>">
							<p class="description">
								<?php esc_html_e( 'Sayfanın altında ve iletişim kısmında görünür. Boş bırakılırsa hiç yazılmıyor — uydurulmuyor.', 'animeh' ); ?>
							</p>
						</td>
					</tr>
					<tr>
						<th scope="row"><label for="animeh-app-contact"><?php esc_html_e( 'İletişim e-postası', 'animeh' ); ?></label></th>
						<td>
							<input type="email" id="animeh-app-contact" name="app_page_contact" class="regular-text"
								value="<?php echo esc_attr( $app_page['contact'] ); ?>">
							<p class="description">
								<?php
								if ( '' === $app_page['contact'] ) {
									esc_html_e( 'Boş. Reklam ağları başvuruda genellikle çalışan bir iletişim adresi arar; boşken sayfada iletişim bölümü hiç çizilmiyor.', 'animeh' );
								} else {
									esc_html_e( 'Sayfada bağlantı olarak görünüyor.', 'animeh' );
								}
								?>
							</p>
						</td>
					</tr>
					<tr>
						<th scope="row"><label for="animeh-app-download"><?php esc_html_e( 'İndirme adresi', 'animeh' ); ?></label></th>
						<td>
							<input type="url" id="animeh-app-download" name="app_page_download" class="large-text code"
								value="<?php echo esc_attr( $app_page['download'] ); ?>">
							<p class="description">
								<?php esc_html_e( 'Boş bırakılırsa GitHub Actions\'ın her derlemede üzerine yazdığı sabit adrese düşer. O adres sürümden sürüme değişmiyor, yani bir kez verilip unutulabilir.', 'animeh' ); ?>
							</p>
						</td>
					</tr>
					<tr>
						<th scope="row"><label for="animeh-app-repo"><?php esc_html_e( 'Kaynak kod adresi', 'animeh' ); ?></label></th>
						<td>
							<input type="url" id="animeh-app-repo" name="app_page_repo" class="large-text code"
								value="<?php echo esc_attr( $app_page['repo'] ); ?>">
						</td>
					</tr>
				</table>

				<h2><?php esc_html_e( 'Reklamlar', 'animeh' ); ?></h2>
				<p class="description">
					<?php esc_html_e( 'Bölüm oynatıcısının içinde, belirli aralıklarla gösterilen video reklamlar (VAST). Yalnızca bölüm oynatıcısında — manga okuyucusunda ve AnimehTok akışında reklam yok.', 'animeh' ); ?>
				</p>
				<p class="description">
					<?php esc_html_e( 'Ayar burada duruyor çünkü uygulamanın içindeki bir anahtar yalnızca tek bir telefonu etkilerdi. Buradaki değişiklik, uygulamalar açılışta ayarları sorduğu için herkese ulaşıyor — kapatmak da dahil.', 'animeh' ); ?>
				</p>
				<?php $ads = AdSettings::load(); ?>
				<table class="form-table" role="presentation">
					<tr>
						<th scope="row"><?php esc_html_e( 'Reklamlar', 'animeh' ); ?></th>
						<td>
							<label>
								<input type="checkbox" name="ads_enabled" value="1" <?php checked( $ads['enabled'] ); ?>>
								<?php esc_html_e( 'Açık', 'animeh' ); ?>
							</label>
							<p class="description">
								<?php esc_html_e( 'Kapalıyken uygulamaya reklam adresi hiç gönderilmiyor, yani hiçbir istek de yapılmıyor.', 'animeh' ); ?>
							</p>
						</td>
					</tr>
					<tr>
						<th scope="row"><label for="animeh-ads-tag"><?php esc_html_e( 'VAST adresi', 'animeh' ); ?></label></th>
						<td>
							<input type="url" id="animeh-ads-tag" name="ads_tag" class="large-text code"
								value="<?php echo esc_attr( $ads['tag'] ); ?>"
								placeholder="https://s.magsrv.com/v1/vast.php?idz=...">
							<p class="description">
								<?php esc_html_e( 'Reklam ağının zone ekranından aldığın In-Stream Video (VAST) adresi. Zone numarası bu adresin içinde, ayrıca girilmiyor.', 'animeh' ); ?>
							</p>
						</td>
					</tr>
					<tr>
						<th scope="row"><label for="animeh-ads-interval"><?php esc_html_e( 'Aralık', 'animeh' ); ?></label></th>
						<td>
							<input type="number" id="animeh-ads-interval" name="ads_interval" class="small-text"
								min="<?php echo esc_attr( (string) AdSettings::MIN_INTERVAL ); ?>"
								max="<?php echo esc_attr( (string) AdSettings::MAX_INTERVAL ); ?>"
								value="<?php echo esc_attr( (string) $ads['interval'] ); ?>">
							<?php esc_html_e( 'saniye', 'animeh' ); ?>
							<p class="description">
								<?php
								printf(
									/* translators: 1: the interval in minutes, 2: the smallest allowed interval in seconds. */
									esc_html__( 'İzlenen süreye göre — duraklatılan süre sayılmıyor. Şu an %1$s dakikada bir. En az %2$s saniye: daha sıkı bir aralık bölümü izlenemez yapar, ve kimsenin kalmadığı bir bölüm daha az kazandırır.', 'animeh' ),
									esc_html( number_format_i18n( $ads['interval'] / 60, 1 ) ),
									esc_html( (string) AdSettings::MIN_INTERVAL )
								);
								?>
							</p>
						</td>
					</tr>
					<tr>
						<th scope="row"><?php esc_html_e( 'Başta da göster', 'animeh' ); ?></th>
						<td>
							<label>
								<input type="checkbox" name="ads_preroll" value="1" <?php checked( $ads['preroll'] ); ?>>
								<?php esc_html_e( 'Bölüm başlar başlamaz bir reklam (pre-roll)', 'animeh' ); ?>
							</label>
							<p class="description">
								<?php esc_html_e( 'Kapalıyken ilk reklam yukarıdaki aralığın sonunda çıkıyor. Açmak geliri artırır ama her bölüm başında bekleme demek.', 'animeh' ); ?>
							</p>
						</td>
					</tr>
					<tr>
						<th scope="row"><?php esc_html_e( 'Atlama', 'animeh' ); ?></th>
						<td>
							<label>
								<input type="checkbox" name="ads_skippable" value="1" <?php checked( $ads['skippable'] ); ?>>
								<?php esc_html_e( 'Reklam atlanabilsin', 'animeh' ); ?>
							</label>
							<p>
								<label for="animeh-ads-skip">
									<?php esc_html_e( 'Atlama düğmesi şu kadar saniye sonra çıksın:', 'animeh' ); ?>
								</label>
								<input type="number" id="animeh-ads-skip" name="ads_skip_after" class="small-text"
									min="0" max="<?php echo esc_attr( (string) AdSettings::MAX_SKIP_AFTER ); ?>"
									value="<?php echo esc_attr( (string) $ads['skip_after'] ); ?>">
							</p>
							<p class="description">
								<?php esc_html_e( 'Reklamın kendisi bir atlama süresi bildiriyorsa o geçerli; buradaki değer yalnızca bildirmeyenler için. Atlanamayan reklam, uygulamanın silinmesine giden şekildir — silinen uygulama hiç reklam göstermez.', 'animeh' ); ?>
							</p>
						</td>
					</tr>
					<tr>
						<th scope="row"><label for="animeh-ads-notice"><?php esc_html_e( 'Reklam öncesi not', 'animeh' ); ?></label></th>
						<td>
							<textarea id="animeh-ads-notice" name="ads_notice" class="large-text" rows="2"
								maxlength="<?php echo esc_attr( (string) AdSettings::MAX_NOTICE_LENGTH ); ?>"><?php echo esc_textarea( $ads['notice'] ); ?></textarea>
							<p>
								<label for="animeh-ads-notice-seconds">
									<?php esc_html_e( 'Not şu kadar saniye gösterilsin (0: gösterme):', 'animeh' ); ?>
								</label>
								<input type="number" id="animeh-ads-notice-seconds" name="ads_notice_seconds" class="small-text"
									min="0" max="<?php echo esc_attr( (string) AdSettings::MAX_NOTICE_SECONDS ); ?>"
									value="<?php echo esc_attr( (string) $ads['notice_seconds'] ); ?>">
							</p>
							<p class="description">
								<?php esc_html_e( 'Her reklamdan önce, tek başına ve birlikte izlerken, "Reklam N saniye içinde başlıyor" başlığıyla bu yazı gösterilir.', 'animeh' ); ?>
							</p>
						</td>
					</tr>
				</table>

				<h2><?php esc_html_e( 'Hayalet bağlantı sayfası (tok/<slug>)', 'animeh' ); ?></h2>
				<p class="description">
					<?php
					printf(
						/* translators: %s: the folder the files are copied into. */
						esc_html__( 'Paylaşılan bir video bağlantısı uygulama kurulu değilken 404 yerine bu sayfaya düşsün diye, hazır iki dosya sitenin köküne, WordPress\'in önüne kopyalanır: %s. Yardımcı program /app sayfasını açar, uygulama kuruluysa bağlantıyı uygulama alır.', 'animeh' ),
						'<code>' . esc_html( trailingslashit( ABSPATH ) . 'tok/' ) . '</code>'
					);
					?>
				</p>
				<p class="description">
					<?php
					if ( self::ghost_installed() ) {
						printf(
							/* translators: %s: the address of the ghost page. */
							esc_html__( 'Kopyalanmış görünüyor. Denemek için: %s', 'animeh' ),
							'<code>' . esc_html( home_url( '/tok/ornek-video' ) ) . '</code>'
						);
					} else {
						esc_html_e( 'Henüz kopyalanmadı; bağlantılar şu an 404 veriyor olabilir.', 'animeh' );
					}
					?>
				</p>
				<p>
					<button type="submit" class="button" name="tok_ghost_install" value="1">
						<?php esc_html_e( 'Dosyaları site köküne kopyala', 'animeh' ); ?>
					</button>
				</p>

				<?php submit_button( __( 'Kaydet', 'animeh' ) ); ?>
			</form>
		</div>
		<?php
	}

	/**
	 * The ghost page as it ships in the plugin.
	 */
	private static function ghost_source(): string {
		return trailingslashit( ANIMEH_PLUGIN_DIR ) . 'assets/tok-ghost/';
	}

	/**
	 * Where the ghost page lives when the site serves it.
	 */
	private static function ghost_target(): string {
		return trailingslashit( ABSPATH ) . 'tok/';
	}

	/**
	 * Whether both ghost files are already in place.
	 */
	private static function ghost_installed(): bool {
		$target = self::ghost_target();

		return file_exists( $target . 'index.html' ) && file_exists( $target . '.htaccess' );
	}

	/**
	 * Copy the ghost files into the site root.
	 *
	 * Both files or neither: an index that lands without its .htaccess answers
	 * only the bare /tok/ address and every real link stays a 404, which looks
	 * broken in a way the site cannot see.
	 *
	 * @return array{type: string, text: string}
	 */
	private static function install_ghost(): array {
		$source = self::ghost_source();
		$target = self::ghost_target();

		if ( ! is_dir( $source ) ) {
			return array(
				'type' => 'error',
				'text' => __( 'Eklenti içindeki hayalet sayfa dosyaları bulunamadı.', 'animeh' ),
			);
		}

		if ( ! wp_mkdir_p( $target ) ) {
			return array(
				'type' => 'error',
				'text' => __( 'tok/ klasörü oluşturulamadı; dosya izinlerini kontrol et.', 'animeh' ),
			);
		}

		$failed = array();

		foreach ( array( 'index.html', '.htaccess' ) as $file ) {
			if ( ! @copy( $source . $file, $target . $file ) ) { // phpcs:ignore WordPress.PHP.NoSilencedErrors.Discouraged
				$failed[] = $file;
			}
		}

		if ( array() !== $failed ) {
			return array(
				'type' => 'error',
				'text' => sprintf(
					/* translators: %s: file names. */
					__( 'Kopyalanamayan dosyalar: %s', 'animeh' ),
					implode( ', ', $failed )
				),
			);
		}

		return array(
			'type' => 'success',
			'text' => sprintf(
				/* translators: %s: the folder the files were copied into. */
				__( 'Hayalet sayfa kuruldu: %s', 'animeh' ),
				$target
			),
		);
	}

	/**
	 * Apply a submitted form.
	 *
	 * @return array<int, array{type: string, text: string}> Notices to draw.
	 */
	private static function maybe_save(): array {
		if ( ! isset( $_POST['_wpnonce'] ) ) {
			return array();
		}

		if ( ! check_admin_referer( self::NONCE ) ) {
			// check_admin_referer already dies on failure; this is here so a
			// reader does not have to know that to see the path is guarded.
			return array();
		}

		$notices = array();

		if ( isset( $_POST['tok_ghost_install'] ) ) {
			$notices[] = self::install_ghost();
		}

		TmdbClient::save_settings(
			array(
				// Empty keeps whatever is stored, so the masked placeholder in
				// the field is not a way to wipe a working key by saving.
				'key'      => isset( $_POST['tmdb_key'] ) ? trim( (string) wp_unslash( $_POST['tmdb_key'] ) ) : '',
				'language' => isset( $_POST['tmdb_language'] ) ? sanitize_text_field( wp_unslash( $_POST['tmdb_language'] ) ) : '',
				'enabled'  => isset( $_POST['tmdb_enabled'] ),
			)
		);

		TenraiClient::save_settings(
			array(
				'base'    => isset( $_POST['tenrai_base'] ) ? esc_url_raw( wp_unslash( $_POST['tenrai_base'] ) ) : '',
				'key'     => isset( $_POST['tenrai_key'] ) ? trim( (string) wp_unslash( $_POST['tenrai_key'] ) ) : '',
				'enabled' => isset( $_POST['tenrai_enabled'] ),
			)
		);

		$firebase = FirebaseClient::save_settings(
			array(
				'database_url'    => isset( $_POST['firebase_database_url'] ) ? esc_url_raw( wp_unslash( $_POST['firebase_database_url'] ) ) : '',
				'project_id'      => isset( $_POST['firebase_project_id'] ) ? sanitize_text_field( wp_unslash( $_POST['firebase_project_id'] ) ) : '',
				'api_key'         => isset( $_POST['firebase_api_key'] ) ? sanitize_text_field( wp_unslash( $_POST['firebase_api_key'] ) ) : '',
				'app_id'          => isset( $_POST['firebase_app_id'] ) ? sanitize_text_field( wp_unslash( $_POST['firebase_app_id'] ) ) : '',
				'sender_id'       => isset( $_POST['firebase_sender_id'] ) ? sanitize_text_field( wp_unslash( $_POST['firebase_sender_id'] ) ) : '',
				// Deliberately not sanitised: it is a JSON document with a PEM
				// in it, and every sanitiser WordPress has would corrupt one.
				// It is validated by being parsed, and stored encrypted.
				'service_account' => isset( $_POST['firebase_service_account'] ) ? trim( (string) wp_unslash( $_POST['firebase_service_account'] ) ) : '',
				'enabled'         => isset( $_POST['firebase_enabled'] ),
			)
		);

		if ( $firebase instanceof WP_Error ) {
			$notices[] = array( 'type' => 'error', 'text' => $firebase->get_error_message() );
		}

		$update = AppUpdateSettings::save(
			array(
				'enabled' => isset( $_POST['update_enabled'] ),
				'version' => isset( $_POST['update_version'] ) ? sanitize_text_field( wp_unslash( $_POST['update_version'] ) ) : '',
				'url'     => isset( $_POST['update_url'] ) ? (string) wp_unslash( $_POST['update_url'] ) : '',
				'notes'   => isset( $_POST['update_notes'] ) ? (string) wp_unslash( $_POST['update_notes'] ) : '',
				'help'    => isset( $_POST['update_help'] ) ? (string) wp_unslash( $_POST['update_help'] ) : '',
			)
		);

		// A switch that is on but cannot do anything says so, rather than
		// looking like the app ignored it.
		if ( $update['enabled'] && ( '' === $update['version'] || '' === $update['url'] ) ) {
			$notices[] = array(
				'type' => 'error',
				'text' => __( 'Güncelleme açık ama sürüm numarası ya da indirme bağlantısı geçersiz. İkisi de doğru girilene kadar güncelleme ekranı çıkmaz.', 'animeh' ),
			);
		}

		if ( isset( $_POST['firebase_push_rules'] ) ) {
			$pushed = FirebaseClient::push_rules();
			$notices[] = $pushed instanceof WP_Error
				? array( 'type' => 'error', 'text' => $pushed->get_error_message() )
				: array( 'type' => 'success', 'text' => __( 'Oda kuralları Firebase\'e yüklendi.', 'animeh' ) );
		}

		update_option( AuthController::REGISTRATION_OPTION, isset( $_POST['registration_open'] ) ? 1 : 0, true );
		update_option( \Animeh\Storage\EmailVerification::ENABLED_OPTION, isset( $_POST['email_verification'] ) ? 1 : 0, true );

		$mail_from = isset( $_POST['mail_from'] ) ? sanitize_email( wp_unslash( (string) $_POST['mail_from'] ) ) : '';
		update_option( \Animeh\Storage\Mailer::FROM_OPTION, $mail_from, true );

		if ( isset( $_POST['mail_test'] ) ) {
			$me     = wp_get_current_user();
			$tested = \Animeh\Storage\Mailer::send_test( (string) $me->user_email );

			$notices[] = $tested instanceof WP_Error
				? array( 'type' => 'error', 'text' => sprintf( /* translators: %s: error. */ __( 'Test e-postası gönderilemedi: %s', 'animeh' ), $tested->get_error_message() ) )
				: array( 'type' => 'success', 'text' => sprintf( /* translators: %s: address. */ __( 'Test e-postası %s adresine gönderildi. Gelen kutusunda yoksa spam klasörüne de bak.', 'animeh' ), $me->user_email ) );
		}

		if ( isset( $_POST['web_url'] ) ) {
			WebSite::save_url( (string) wp_unslash( $_POST['web_url'] ) );
		}
		if ( isset( $_POST['web_origins'] ) ) {
			WebSite::save_origins( (string) wp_unslash( $_POST['web_origins'] ) );
		}

		if ( isset( $_POST['web_proxy_generate'] ) ) {
			$generated = WebSite::generate_proxy_key();
			WebSite::save_proxy_key( $generated );

			$notices[] = array(
				'type' => 'warning',
				/* translators: %s: the new key. */
				'text' => sprintf( __( 'Yeni vekil anahtarı (yalnız şimdi gösteriliyor, web sitesinin gizli değişkenine kaydet): %s', 'animeh' ), $generated ),
			);
		} elseif ( isset( $_POST['web_proxy_remove'] ) ) {
			WebSite::save_proxy_key( '' );
		} elseif ( isset( $_POST['web_proxy_key'] ) && '' !== trim( (string) wp_unslash( $_POST['web_proxy_key'] ) ) ) {
			WebSite::save_proxy_key( (string) wp_unslash( $_POST['web_proxy_key'] ) );
		}

		$fingerprints = AppLinks::save(
			isset( $_POST['app_fingerprints'] ) ? (string) wp_unslash( $_POST['app_fingerprints'] ) : ''
		);

		// Said out loud, because a fingerprint that quietly failed to parse
		// looks exactly like one that was saved and did not work.
		if ( isset( $_POST['app_fingerprints'] ) && '' !== trim( (string) wp_unslash( $_POST['app_fingerprints'] ) ) && array() === $fingerprints ) {
			$notices[] = array(
				'type' => 'error',
				'text' => __( 'Parmak izi okunamadı. SHA-256 parmak izi 64 onaltılık karakterdir — SHA-1 satırını yapıştırmış olabilirsin.', 'animeh' ),
			);
		}

		$app_page = AppPage::save(
			array(
				'enabled'   => isset( $_POST['app_page_enabled'] ),
				'publisher' => isset( $_POST['app_page_publisher'] ) ? (string) wp_unslash( $_POST['app_page_publisher'] ) : '',
				'contact'   => isset( $_POST['app_page_contact'] ) ? (string) wp_unslash( $_POST['app_page_contact'] ) : '',
				'download'  => isset( $_POST['app_page_download'] ) ? (string) wp_unslash( $_POST['app_page_download'] ) : '',
				'repo'      => isset( $_POST['app_page_repo'] ) ? (string) wp_unslash( $_POST['app_page_repo'] ) : '',
			)
		);

		// An address that failed validation is dropped silently by `save`, and
		// a contact line missing from a verification page is the kind of thing
		// nobody notices until the reviewer asks for one.
		if ( isset( $_POST['app_page_contact'] ) && '' !== trim( (string) wp_unslash( $_POST['app_page_contact'] ) ) && '' === $app_page['contact'] ) {
			$notices[] = array(
				'type' => 'error',
				'text' => __( 'İletişim e-postası geçerli görünmedi ve kaydedilmedi. Sayfada iletişim bölümü çizilmeyecek.', 'animeh' ),
			);
		}

		$ads = AdSettings::save(
			array(
				'enabled'    => isset( $_POST['ads_enabled'] ),
				'tag'        => isset( $_POST['ads_tag'] ) ? (string) wp_unslash( $_POST['ads_tag'] ) : '',
				'interval'   => isset( $_POST['ads_interval'] ) ? (string) wp_unslash( $_POST['ads_interval'] ) : '',
				'skippable'  => isset( $_POST['ads_skippable'] ),
				'skip_after' => isset( $_POST['ads_skip_after'] ) ? (string) wp_unslash( $_POST['ads_skip_after'] ) : '',
				'preroll'    => isset( $_POST['ads_preroll'] ),
				'notice'         => isset( $_POST['ads_notice'] ) ? (string) wp_unslash( $_POST['ads_notice'] ) : '',
				'notice_seconds' => isset( $_POST['ads_notice_seconds'] ) ? (string) wp_unslash( $_POST['ads_notice_seconds'] ) : '',
			)
		);

		// Turning advertising on without an address turns nothing on: the
		// config stays empty and no app ever asks for an ad. Said out loud,
		// because a ticked box that did nothing looks exactly like a bug in
		// the app rather than a field left blank here.
		if ( $ads['enabled'] && '' === $ads['tag'] ) {
			$notices[] = array(
				'type' => 'error',
				'text' => __( 'Reklamlar açık ama VAST adresi boş ya da okunamadı — yalnızca http ve https kabul ediliyor. Adres girilene kadar hiçbir reklam gösterilmeyecek.', 'animeh' ),
			);
		}

		$base   = isset( $_POST['api_base'] ) ? trim( (string) wp_unslash( $_POST['api_base'] ) ) : '';
		$stored = AuthController::set_public_base( $base );

		if ( $stored instanceof WP_Error ) {
			$notices[] = array( 'type' => 'error', 'text' => $stored->get_error_message() );
		} else {
			$notices[] = array( 'type' => 'success', 'text' => __( 'Ayarlar kaydedildi.', 'animeh' ) );
		}

		return $notices;
	}
}
