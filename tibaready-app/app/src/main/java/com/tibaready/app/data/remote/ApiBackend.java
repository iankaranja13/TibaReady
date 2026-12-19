package com.tibaready.app.data.remote;

import androidx.annotation.NonNull;

import com.google.gson.Gson;
import com.tibaready.app.data.repo.AuthRepository;
import com.tibaready.app.data.repo.DataChangeBus;
import com.tibaready.app.data.repo.FacilityRepository;
import com.tibaready.app.data.repo.NoteStructurer;
import com.tibaready.app.data.repo.ReferralExtractor;
import com.tibaready.app.data.repo.ReferralRepository;
import com.tibaready.app.data.repo.ReferralTracker;
import com.tibaready.app.data.session.SessionManager;

import java.util.concurrent.TimeUnit;

import okhttp3.Interceptor;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.logging.HttpLoggingInterceptor;
import retrofit2.Retrofit;
import retrofit2.converter.gson.GsonConverterFactory;

/**
 * Wires the repositories to the TibaReady backend API.
 *
 * <p>Two HTTP clients share one connection pool. The plain one is used only to refresh tokens, so
 * a refresh can never wait on, or recurse into, the authenticated client. The authenticated one
 * attaches the access token to every request except sign-in and refresh, and retries once after a
 * 401 with a refreshed token.
 */
public final class ApiBackend {

    private static final String HEADER_AUTHORIZATION = "Authorization";

    public final AuthRepository auth;
    public final ReferralRepository referrals;
    public final FacilityRepository facilities;
    public final NoteStructurer notes;
    public final ReferralExtractor capture;

    /**
     * @param baseUrl     the API root, for example {@code https://example.org/api/v1/}
     * @param logRequests log one line per request (method, URL, status). Bodies are never logged,
     *                    because they carry clinical data, and the Authorization header is redacted.
     */
    public ApiBackend(@NonNull String baseUrl, @NonNull SessionManager sessions,
                      @NonNull DataChangeBus bus, @NonNull ReferralTracker tracker, boolean logRequests) {
        String root = baseUrl.endsWith("/") ? baseUrl : baseUrl + "/";
        Gson gson = GsonFactory.create();

        OkHttpClient.Builder plainBuilder = new OkHttpClient.Builder()
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(30, TimeUnit.SECONDS)
                .writeTimeout(30, TimeUnit.SECONDS);
        if (logRequests) {
            HttpLoggingInterceptor logging = new HttpLoggingInterceptor();
            logging.redactHeader(HEADER_AUTHORIZATION);
            logging.setLevel(HttpLoggingInterceptor.Level.BASIC);
            plainBuilder.addInterceptor(logging);
        }
        OkHttpClient plain = plainBuilder.build();

        TibaApi refreshApi = retrofit(root, plain, gson).create(TibaApi.class);
        TokenManager tokens = new TokenManager(sessions, refreshApi);

        Interceptor attachToken = chain -> {
            Request request = chain.request();
            if (isTokenEndpoint(request)) {
                return chain.proceed(request);
            }
            String token = tokens.freshAccessTokenBlocking();
            if (token == null) {
                return chain.proceed(request);
            }
            return chain.proceed(request.newBuilder()
                    .header(HEADER_AUTHORIZATION, "Bearer " + token)
                    .build());
        };

        OkHttpClient authed = plain.newBuilder()
                // Runs before the logging interceptor inherited from the plain client.
                .addInterceptor(attachToken)
                .authenticator((route, response) -> {
                    Request failed = response.request();
                    if (isTokenEndpoint(failed) || response.priorResponse() != null) {
                        // Wrong password, or the retry was rejected too: give up.
                        return null;
                    }
                    String header = failed.header(HEADER_AUTHORIZATION);
                    String failedToken = header != null && header.startsWith("Bearer ")
                            ? header.substring("Bearer ".length()) : null;
                    String fresh = tokens.refreshBlocking(failedToken);
                    if (fresh == null || fresh.equals(failedToken)) {
                        return null;
                    }
                    return failed.newBuilder()
                            .header(HEADER_AUTHORIZATION, "Bearer " + fresh)
                            .build();
                })
                // The AI drafting call waits on a language model.
                .readTimeout(60, TimeUnit.SECONDS)
                .build();

        TibaApi api = retrofit(root, authed, gson).create(TibaApi.class);

        ApiFacilityRepository facilityRepository = new ApiFacilityRepository(api, sessions, bus);
        auth = new ApiAuthRepository(api, sessions, tracker);
        referrals = new ApiReferralRepository(api, sessions, bus, tracker);
        facilities = facilityRepository;
        notes = new ApiNoteStructurer(api);
        capture = new UnavailableReferralExtractor();
    }

    private static boolean isTokenEndpoint(@NonNull Request request) {
        String path = request.url().encodedPath();
        return path.endsWith(TibaApi.PATH_LOGIN) || path.endsWith(TibaApi.PATH_REFRESH);
    }

    @NonNull
    private static Retrofit retrofit(@NonNull String baseUrl, @NonNull OkHttpClient client, @NonNull Gson gson) {
        return new Retrofit.Builder()
                .baseUrl(baseUrl)
                .client(client)
                .addConverterFactory(GsonConverterFactory.create(gson))
                .build();
    }
}
