#define DISCORDPP_IMPLEMENTATION
#include <discordpp.h>
#include <jni.h>
#include <atomic>
#include <memory>
#include <string>

// All SDK calls run on Android's main dispatcher.
static std::atomic<unsigned> revision{0};
static std::atomic<int> status{0};
static std::shared_ptr<discordpp::Client> client;
static std::string readBytes(JNIEnv* env, jbyteArray bytes) {
    std::string result(env->GetArrayLength(bytes), '\0');
    env->GetByteArrayRegion(bytes, 0, result.size(), reinterpret_cast<jbyte*>(result.data()));
    return result;
}
#define JNI(name) Java_com_music_chordly_data_discord_SocialPresence_##name
// Separate the OAuth session lifetime from individual presence updates.
// Never put credentials in preferences, logs, JNI strings or a Chordly request.
static unsigned session = 0;
static int auth = 0; // idle, authorizing, ready, failed, reconnecting
static std::string refresh;
static bool rotated = false;
static std::string browserVerifier;
static bool sdkAuthorizing = false;
static void resetSession() {
    ++session;
    ++revision;
    status = 0;
    rotated = false;
    refresh.clear();
    browserVerifier.clear();
    if (client) {
        if (sdkAuthorizing) client->AbortAuthorize();
        sdkAuthorizing = false;
        client->ClearRichPresence();
        client->Disconnect();
        client.reset();
    }
    auth = 0;
}

static discordpp::Client::TokenExchangeCallback tokens(unsigned ticket, bool initial) {
    return [ticket, initial](discordpp::ClientResult result, std::string access,
            std::string nextRefresh, discordpp::AuthorizationTokenType type, int32_t, std::string) {
        if (ticket != session || !client) return;
        if (!result.Successful() || access.empty()) {
            using Http = discordpp::HttpStatusCode;
            const auto statusCode = result.Status();
            auth = (statusCode == Http::BadRequest || statusCode == Http::Unauthorized ||
                    statusCode == Http::Forbidden) ? 5 : 3;
            return;
        }
        if (!nextRefresh.empty()) { refresh = std::move(nextRefresh); rotated = true; }
        client->UpdateToken(type, std::move(access), [ticket, initial](discordpp::ClientResult updated) {
            if (ticket != session || !client) return;
            if (!updated.Successful()) { auth = 3; return; }
            if (initial) client->Connect();
        });
    };
}

static void beginSession(jlong id) {
    resetSession();
    const auto ticket = session;
    auth = 1;
    client = std::make_shared<discordpp::Client>();
    client->SetEngineManagedAudioSession(true);
    client->SetStatusChangedCallback([ticket](discordpp::Client::Status state, discordpp::Client::Error, int32_t) {
        if (ticket != session) return;
        using State = discordpp::Client::Status;
        if (state == State::Ready) auth = 2;
        if (state == State::Reconnecting) auth = 4;
        if (state == State::Disconnected && auth != 5) auth = 3;
    });
    client->SetTokenExpirationCallback([ticket,id]() {
        if (ticket != session || !client) return;
        if (refresh.empty()) { auth = 3; return; }
        client->RefreshToken(id, refresh, tokens(ticket, false));
    });
}

extern "C" JNIEXPORT void JNICALL JNI(resumeGrant)(JNIEnv* env, jobject, jlong id, jbyteArray bytes) {
    beginSession(id);
    refresh = readBytes(env, bytes);
    client->RefreshToken(id, refresh, tokens(session, true));
}

extern "C" JNIEXPORT jbyteArray JNICALL JNI(takeRotation)(JNIEnv* env, jobject) {
    if (!rotated || refresh.empty()) return nullptr;
    auto bytes = env->NewByteArray(refresh.size());
    if (!bytes) return nullptr;
    env->SetByteArrayRegion(bytes, 0, refresh.size(), reinterpret_cast<const jbyte*>(refresh.data()));
    rotated = false;
    return bytes;
}

extern "C" JNIEXPORT jstring JNICALL JNI(browserChallenge)(JNIEnv* env, jobject, jlong id) {
    beginSession(id);
    auto verifier = client->CreateAuthorizationCodeVerifier();
    browserVerifier = verifier.Verifier();
    const auto challenge = verifier.Challenge().Challenge();
    return env->NewStringUTF(challenge.c_str());
}
extern "C" JNIEXPORT jstring JNICALL JNI(browserScopes)(JNIEnv* env, jobject) {
    const auto scopes = discordpp::Client::GetDefaultPresenceScopes();
    return env->NewStringUTF(scopes.c_str());
}
extern "C" JNIEXPORT void JNICALL JNI(completeBrowser)(JNIEnv* env, jobject, jlong id, jbyteArray code, jbyteArray redirect) {
    if (!client || auth != 1 || browserVerifier.empty()) return;
    std::string verifier;
    verifier.swap(browserVerifier);
    const auto uri = readBytes(env, redirect);
    client->GetToken(id, readBytes(env, code), verifier, uri, tokens(session, true));
}

extern "C" JNIEXPORT void JNICALL JNI(authorize)(JNIEnv*, jobject, jlong id) {
    beginSession(id);
    sdkAuthorizing = true;
    const auto ticket = session;
    auto verifier = client->CreateAuthorizationCodeVerifier();
    discordpp::AuthorizationArgs args;
    args.SetClientId(id);
    args.SetScopes(discordpp::Client::GetDefaultPresenceScopes());
    args.SetCodeChallenge(verifier.Challenge());
    client->Authorize(args, [ticket,id,secret=verifier.Verifier()](discordpp::ClientResult result,
            std::string code, std::string uri) {
        if (ticket != session || !client) return;
        sdkAuthorizing = false;
        if (!result.Successful() || code.empty()) { auth = 3; return; }
        client->GetToken(id, code, secret, uri, tokens(ticket, true));
    });
}
extern "C" JNIEXPORT jint JNICALL JNI(connection)(JNIEnv*, jobject) {
    discordpp::RunCallbacks();
    return auth;
}
extern "C" JNIEXPORT void JNICALL JNI(disconnect)(JNIEnv*, jobject) { resetSession(); }

extern "C" JNIEXPORT void JNICALL JNI(update)(JNIEnv* env, jobject, jlong id,
        jbyteArray title, jbyteArray artist, jbyteArray art, jlong start, jlong end, jobjectArray buttons) {
    if (!client || auth != 2) return;
    discordpp::Activity activity;
    activity.SetType(discordpp::ActivityTypes::Listening);
    activity.SetDetails(readBytes(env, title));
    activity.SetState(readBytes(env, artist));
    discordpp::ActivityAssets assets;
    const auto cover = readBytes(env, art);
    assets.SetLargeImage(cover);
    assets.SetLargeText(readBytes(env, title));
    if (cover != "chordly") {
        assets.SetSmallImage("chordly");
        assets.SetSmallText("Chordly");
    }
    activity.SetAssets(assets);
    discordpp::ActivityTimestamps timestamps;
    if (start > 0) timestamps.SetStart(start);
    if (end > start && end > 0) timestamps.SetEnd(end);
    activity.SetTimestamps(timestamps);
    for (int i = 0; i + 1 < env->GetArrayLength(buttons); i += 2) {
        discordpp::ActivityButton button;
        button.SetLabel(readBytes(env, static_cast<jbyteArray>(env->GetObjectArrayElement(buttons, i))));
        button.SetUrl(readBytes(env, static_cast<jbyteArray>(env->GetObjectArrayElement(buttons, i + 1))));
        activity.AddButton(button);
    }
    const auto request = ++revision;
    status = 1;
    client->UpdateRichPresence(activity, [request](discordpp::ClientResult result) {
        if (request == revision) status = result.Successful() ? 2 : 3;
    });
}
extern "C" JNIEXPORT jint JNICALL JNI(pump)(JNIEnv*, jobject) { discordpp::RunCallbacks(); return status.load(); }
extern "C" JNIEXPORT void JNICALL JNI(stop)(JNIEnv*, jobject) {
    ++revision;
    status = 0;
    if (client) {
        client->ClearRichPresence();
        discordpp::RunCallbacks();
        if (auth == 0) client.reset();
    }
}
