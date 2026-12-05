Blind Hub v2.0
- Android: Kotlin (app/), package ID unchanged. Windows: Electron (electron/), `cd electron && npm install && npm start` / `npm run dist`.

- Server: server/ (Firestore balance, Telegram bot: Allot Money / Reset Balance, /allot, /resetbalance, /balance).
- Run push_to_github.bat: creates upload.jks if missing, copies its Base64 to the clipboard, pushes. GitHub Actions then builds BlindHub-playstore-signed-yes.aab (Play Store), BlindHub-release-signed-yes.apk (install) and the Windows .exe. Files named "-no" mean the signing secrets are missing.
- Removed: Aeroplane Simulator. No Titanic module exists in this project.

v4.1:
- लॉगिन अब यूज़रनेम और पासवर्ड से (पुरानी आईडी भी चलती है); हर यूज़रनेम अनोखा।
- Telegram जोड़ना और पासवर्ड भूलने पर Telegram कोड से रीसेट।
- 13 से कम उम्र: अभिभावक की आवाज़ की ऑडियो फ़ाइल अपलोड (माइक्रोफ़ोन की अनुमति नहीं), एडमिन बॉट को फ़ाइल जाती है, भेजते ही खाता चालू; एडमिन /suspend नाम से रोक सकता है।
- एडमिन: /notifyuser नाम पाठ (निजी सूचना), /suspend, /unsuspend; ban/allot/balance अब यूज़रनेम से भी।
- ऑनलाइन बाइक रेस (दो दोस्त): कोड से कमरा, 5 सेकंड की गिनती, गैस, ब्रेक, बूस्ट, मोड़ पर फिसलना, आगे-पीछे की घोषणा।
- एक्सप्रेस और लोकल के साइड के नियम; खाता मिटाना; दुकान (12 दिसंबर); गोपनीयता नीति का लिंक।
- सर्वर जाँचें: test/run.js, admin.js, account.js, features.js सब पास।
- v4.2: ऐप खुलते समय बड़े दरवाज़े के खुलने और मैग्नेट खिंचाव की आवाज़ (app_open_door)। पहली किस्त का पहला हिस्सा।
- v4.3: TTS इंजन चुनना (घोषणा और खेल की आवाज़ अलग); सेटिंग में 'आवाज़ की सेटिंग' बटन; Android पर ट्रेन खेल पहले से जुड़ा। बाक़ी खेलों और Windows/वेब में अगले चरण में।
- v4.4: तेज़ गति पर अपने-आप रुकने वाला स्टॉप बंद (100 किमी/घंटा से ऊपर भी नहीं)। रास्ता मांगने का फ़ीचर रहेगा।

v4.10 (सर्वर):
- बॉट: /shop on|off|status (दुकान चालू/बंद), /price आइटम रकम (कीमत), /promo कोड रकम (प्रोमो कोड, हर खिलाड़ी एक बार), /promooff कोड.
- सर्वर: GET /api/shop (सार्वजनिक: खुली है या नहीं, कीमतें), POST /api/shop/buy (गेम रुपये से खरीद, बैलेंस घटता है), POST /api/promo/redeem (प्रोमो से गेम रुपये जुड़ते हैं).
- ऐप का दुकान स्क्रीन अभी सिर्फ़ जानकारी दिखाती है; खरीदने का बटन अगले चरण में।
- v4.11: बॉट में बटन मेन्यू (/menu): दुकान खोलें/बंद, स्थिति, आँकड़े, सूचनाएँ, कमांड सूची. सारी सर्वर जाँचें पास.

v4.12:
- दुकान (ऐप): इंजन खरीदना (तेज़/भारी/सुपर, गेम रुपये से, भुगतान की आवाज़ और घोषणा), प्रोमो कोड, बैंक (सिक्के से गेम रुपये). दुकान और सिक्का बदलना एडमिन के हाथ में (शुरू में बंद).
- खरीदे इंजन ट्रेन खेल में असर करते हैं: तेज़ (रफ़्तार जल्दी), भारी (ब्रेक ज़्यादा), सुपर (दोनों).
- बॉट: /menu बटन, /shop, /price, /promo, /promooff, /convert, /rate; सहमति की ऑडियो के साथ मंज़ूर/नामंज़ूर बटन.
- कमरे का लिंक (कैरम और बाइक रेस): शेयर करने पर वेबसाइट का join.html लिंक जाता है; खुलने पर ऐप खुलकर सीधे कमरे में जुड़ता है (blindhub://join).
- वेबसाइट: join.html नया पेज (web-2.9.3).

v4.13:
- मोटर की गूँज (train_motor) भारी और असली जैसी बनी (परतदार गुर्राहट, कंपन, हवा). फ़ाइल का नाम वही है, कोड नहीं बदला.

v4.14:
- यात्रा शुरू करने से पहले इंजन चुनना (खरीदे इंजनों में से; बदलने के लिए बटन). चुने इंजन का असर लागू.
- दुकान में कस्टम रूट की सूची और खरीद (गेम रुपये से). खरीदा रूट ट्रेन की रूट सूची में दिखता है (सर्वर से लाकर फ़ाइल में सहेजा जाता है).
- बॉट: /routeadd (टेक्स्ट में, कितना भी बड़ा), /routes, /routeprice, /routeon, /routeoff.
- सर्वर: /api/shop में routes, /api/route/:id (सिर्फ़ मालिक को), खरीद में रूट भी. सारी सर्वर जाँचें पास (routes.js सहित).
- आवाज़: हर इंजन की अलग आवाज़ अभी नहीं (यह अगला काम है); अभी सब इंजन एक ही मोटर की आवाज़ में, असर अलग.
- v4.15: साइड माँगने वाली गाड़ी उसी रूट की (लोकल रूट पर लोकल, एक्सप्रेस पर एक्सप्रेस).
- v4.16: Route में express पैरामीटर जोड़ा (कंपाइल त्रुटि ठीक), राजधानी express=true.

v5.0:
- ऑनलाइन रेस: बाइक और कार (6 गाड़ियाँ, हर एक की अलग रफ़्तार, पकड़, ब्रेक, मोड़ पर टिकाव और अलग इंजन की आवाज़), 2 या 3 खिलाड़ी, दूरी 500/1000/1500/3000 मीटर, खुली लॉबी (सारे खुले कमरे, बिना कोड/लिंक), मेज़बान "अभी शुरू करें", नतीजे में पूरा क्रम.
- ट्रेन: हर इंजन (तेज़/भारी/सुपर) की अपनी चालू, बंद और चलने की आवाज़; चालू/बंद की आवाज़ें नए सिरे से; यात्रा शुरू होते ही इंजन चालू की आवाज़.
- ट्रेन: "मेरा रूट जोड़ें (टेक्स्ट फ़ाइल)": खिलाड़ी अपनी रूट फ़ाइल जोड़ता है, फ़ोन पर सहेजी जाती है और रूट की सूची में दिखती है. दुकान में रूट बेचना बंद (सर्वर में सुविधा है पर ऐप में छिपी).
- नया खेल: होटल चलाओ (मेहमान, फ़ैसले, साख, नक़दी, कमरे और स्टाफ़ बढ़ाना).
- सर्वर: /api/race/lobby, /api/race/start, create में vehicle, max, length; join में vehicle. सारी जाँचें पास (race2.js नया).

v5.1 (सर्वर और वेबसाइट):
- एडमिन बॉट: /ticket (टिकट का पूरा विवरण एक संदेश में), /tstatus टिकट नई स्थिति, /tdel टिकट.
- सर्वर: GET /api/ticket/:no (सार्वजनिक, CORS सहित).
- वेबसाइट: ticket.html (टिकट नंबर डालकर स्थिति और विवरण), होम पर Telegram और WhatsApp लिंक, partners पेज हटाया.
- जाँच: test/ticket.js सहित सारी सर्वर जाँचें पास.

v5.2:
- सर्वर: Google से लॉगिन (RS256 जाँच; ईमेल और Google आईडी सहेजी नहीं जाती, सिर्फ़ हैश), पुराने खाते का Google में migrate (वही खाता, नाम, गेम रुपये), आधिकारिक ईमेल पर "Blind Indian Tech Support" और verified निशान, आरक्षित नाम की सुरक्षा, यूज़रनेम बदलना 10 दिन में एक बार, इस महीने का खर्च, रेस की गाड़ियाँ बिकने वाली (मालिकाना जाँच सर्वर पर).
- ऐप: दुकान में रेस की गाड़ियाँ और इस महीने का खर्च; सिक्का बदलने पर सिक्कों की आवाज़, खरीद पर कैश रजिस्टर की आवाज़; रेस में सिर्फ़ मुफ़्त और खरीदी गाड़ियाँ चुनी जा सकती हैं; सेटिंग में यूज़रनेम बदलना.
- ऐप में Google साइन-इन: optional-google-signin/ में तैयार (अलग रखा गया, INSTRUCTIONS.txt देखें).
- डेटाबेस कहीं नहीं मिटता.
- v5.3: गाड़ी की कीमत और गुण सर्वर कॉन्फ़िग से (एडमिन: /vehicle ID रकम), nimble_bike मुफ़्त; GET /api/vehicles; test/vehicles.js जोड़ी.
- v5.4: टिकट सिस्टम पूरी तरह हटाया (सर्वर, एडमिन कमांड). VIP सुपर बाइक (50,000, छिपी, सिर्फ़ ख़रीद के बाद), उसके साथ 40 लीटर भारी ईंधन मुफ़्त, भारी ईंधन 900/लीटर सिर्फ़ VIP में, गलत गाड़ी में डालने पर WRECKED. test/vip.js जोड़ी.
- v5.5: दुकान में VIP बाइक खरीद, भारी/साधारण ईंधन, VIP में ईंधन भरना (ऐप बटन), ईंधन और इंजन फटने की आवाज़ें; tools/support_mail.py (पासवर्ड सिर्फ़ छिपे इनपुट में).
- v6.1 (सर्वर): सिर्फ़-Google लॉगिन (पुराना रजिस्टर/लॉगिन बंद; पुराना खाता /api/legacy/claim से एक बार Google से जुड़ता है), नाम सत्यापन 300 और Anonymous नियम, निलंबन/स्थायी प्रतिबंध के ईमेल, Gems पैक, Golden Pass, BITS पेमेंट (PIN, 4 अंकों की आईडी, 50 Gems कर), दुर्घटना पैच, ईमेल GMAIL_USER और GMAIL_APP_PASSWORD से.
- v6.2: सर्वर पुराने यूज़रनेम लॉगिन को ALLOW_LEGACY_LOGIN=1 से चालू कर सकता है (Google Client ID आने तक). ऐप के नए बटन/स्क्रीन इसी ज़िप में.
- v6.3: ईमेल से 6 अंक का कोड लॉगिन (सर्वर + ऐप), लॉगिन सफल संदेश; GMAIL_USER/GMAIL_APP_PASSWORD से ईमेल.
- v6.3.1 (ईमेल कोड सुधार): /api/email/start अब मेल भेजने का नतीजा जाँचता है (असफल हो तो 503 mail_failed, पहले हमेशा ok:true जाता था); mail.js में ऐप पासवर्ड से खाली जगह/उद्धरण हटते हैं, टाइमआउट, status()/verify(), असली त्रुटि लॉग में; शुरू होते समय SMTP जाँच; वैकल्पिक SMTP_HOST/SMTP_PORT; ऐप में साफ़ संदेश.

v7.0 (Firebase Google sign-in):
- Email-code login is removed (Render blocked SMTP, so codes timed out). Login is now Firebase "Sign in with Google".
- App: GoogleSignIn.kt uses Credential Manager + Firebase Auth and sends the Firebase ID token to POST /api/login/google (also /api/google/link and /api/legacy/claim). OnlineActivity.kt: email panel removed, the Google button signs in directly, clear spoken-friendly error messages.
- Server: google.js has makeFirebaseVerifier (RS256, issuer/audience = your Firebase project, Google provider only). The project ID is read from FIREBASE_KEY automatically (or set FIREBASE_PROJECT_ID). /api/email/start and /api/email/verify are gone. Accounts created with the old email code are adopted automatically when the same verified Gmail signs in with Google (same name, same game rupees). Tests: test/firebase.js replaces test/email.js; all server tests pass.
- Build: app/build.gradle adds firebase-auth, and applies the google-services plugin only when app/google-services.json exists. versionCode 46, versionName 7.0.
- setup-firebase-windows.bat: double-click it. It speaks every step (Windows SAPI voice), reads the SHA-1 and SHA-256 of your release key and the debug key, signs in to Firebase, registers the Android app and fingerprints, waits while you switch on Google in Firebase Authentication, downloads app/google-services.json, and packs a clean zip (no secret keys) into Downloads. It can then run push_to_github.bat. Needs Java 17 and Node.js.
- After the Play Store assigns the app signing key, add its SHA-1 and SHA-256 (Play Console, App integrity) in Firebase project settings.
- Removed: optional-google-signin/ (replaced by this).
