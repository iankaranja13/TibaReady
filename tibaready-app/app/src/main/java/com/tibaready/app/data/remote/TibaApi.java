package com.tibaready.app.data.remote;

import androidx.annotation.Nullable;

import com.tibaready.app.data.model.Facility;
import com.tibaready.app.data.model.Profile;
import com.tibaready.app.data.model.Referral;
import com.tibaready.app.data.remote.ApiModels.DecisionBody;
import com.tibaready.app.data.remote.ApiModels.DraftAiBody;
import com.tibaready.app.data.remote.ApiModels.DraftAiResponse;
import com.tibaready.app.data.remote.ApiModels.LoginBody;
import com.tibaready.app.data.remote.ApiModels.LoginResponse;
import com.tibaready.app.data.remote.ApiModels.MatchResponse;
import com.tibaready.app.data.remote.ApiModels.Page;
import com.tibaready.app.data.remote.ApiModels.ReadinessBody;
import com.tibaready.app.data.remote.ApiModels.ReferralBody;
import com.tibaready.app.data.remote.ApiModels.RefreshBody;
import com.tibaready.app.data.remote.ApiModels.RefreshResponse;
import com.tibaready.app.data.remote.ApiModels.RerouteBody;
import com.tibaready.app.data.remote.ApiModels.StatusBody;

import okhttp3.ResponseBody;
import retrofit2.Call;
import retrofit2.http.Body;
import retrofit2.http.GET;
import retrofit2.http.POST;
import retrofit2.http.Path;
import retrofit2.http.Query;

/** The TibaReady backend API (v1). Paths are relative to the configured base URL. */
interface TibaApi {

    String PATH_LOGIN = "auth/login/";
    String PATH_REFRESH = "auth/refresh/";

    @POST(PATH_LOGIN)
    Call<LoginResponse> login(@Body LoginBody body);

    @POST(PATH_REFRESH)
    Call<RefreshResponse> refresh(@Body RefreshBody body);

    @GET("auth/me/")
    Call<Profile> me();

    @GET("facilities/")
    Call<Page<Facility>> facilities(@Query("can_receive") @Nullable Boolean canReceive,
                                    @Query("admin_status") @Nullable String adminStatus,
                                    @Query("page") int page);

    @GET("facilities/{id}/")
    Call<Facility> facility(@Path("id") String id);

    @POST("facilities/{id}/readiness/")
    Call<ResponseBody> setReadiness(@Path("id") String facilityId, @Body ReadinessBody body);

    @GET("referrals/match/")
    Call<MatchResponse> match(@Query("required_capabilities") String commaSeparatedCapabilities,
                              @Query("emergency_category") @Nullable String emergencyCategory,
                              @Query("allow_limited") @Nullable String allowLimited);

    @GET("referrals/")
    Call<Page<Referral>> referrals(@Query("page") int page);

    @POST("referrals/")
    Call<Referral> createReferral(@Body ReferralBody body);

    @GET("referrals/{id}/")
    Call<Referral> referral(@Path("id") String id);

    @POST("referrals/{id}/decision/")
    Call<Referral> decide(@Path("id") String id, @Body DecisionBody body);

    @POST("referrals/{id}/status/")
    Call<Referral> setStatus(@Path("id") String id, @Body StatusBody body);

    @POST("referrals/{id}/reroute/")
    Call<Referral> reroute(@Path("id") String id, @Body RerouteBody body);

    @POST("referrals/draft-ai/")
    Call<DraftAiResponse> draftAi(@Body DraftAiBody body);
}
