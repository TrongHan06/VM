package com.example.vocabmaster.controller;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import com.example.vocabmaster.R;
import com.example.vocabmaster.model.database.AppDatabase;
import com.example.vocabmaster.model.entity.LearningProgressEntity;
import com.example.vocabmaster.model.entity.QuizEntity;
import com.example.vocabmaster.model.entity.QuizResultEntity;
import com.example.vocabmaster.model.entity.VocabEntity;
import com.google.android.gms.auth.api.signin.GoogleSignIn;
import com.google.android.gms.auth.api.signin.GoogleSignInClient;
import com.google.android.gms.auth.api.signin.GoogleSignInOptions;
import com.google.android.gms.tasks.Task;
import com.google.android.gms.tasks.Tasks;
import com.google.firebase.auth.AuthCredential;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.auth.GoogleAuthProvider;
import com.google.firebase.firestore.DocumentReference;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.QuerySnapshot;
import com.google.firebase.firestore.SetOptions;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Controller quản lý đăng nhập Firebase Authentication và đồng bộ dữ liệu 2 chiều (Push & Pull/Merge)
 * giữa Room Database cục bộ và Cloud Firestore theo mô hình Offline-First.
 */
public class FirebaseSyncController {

    private static final String TAG = "FirebaseSyncController";
    private static FirebaseSyncController instance;

    private final FirebaseAuth auth;
    private final FirebaseFirestore firestore;
    private GoogleSignInClient googleSignInClient;
    private AuthSessionManager authSessionManager;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler mainHandler = createMainHandler();
    private final AtomicBoolean isSyncing = new AtomicBoolean(false);

    private static Handler createMainHandler() {
        try {
            return new Handler(Looper.getMainLooper());
        } catch (Throwable ignored) {
            return null;
        }
    }

    public interface AuthCallback {
        void onSuccess(FirebaseUser user);
        void onError(String errorMessage);
    }

    public interface SyncCallback {
        void onSuccess();
        void onError(String errorMessage);
    }

    public static class DailySettingsMergeDecision {
        public final int mergedTodayWords;
        public final int mergedTotalQuiz;
        public final boolean shouldPullSettingsFields;
        public final boolean needsPushBack;
        public final boolean clearQuizHistoryFlagAfterMerge;

        public DailySettingsMergeDecision(
                int mergedTodayWords,
                int mergedTotalQuiz,
                boolean shouldPullSettingsFields,
                boolean needsPushBack,
                boolean clearQuizHistoryFlagAfterMerge) {
            this.mergedTodayWords = mergedTodayWords;
            this.mergedTotalQuiz = mergedTotalQuiz;
            this.shouldPullSettingsFields = shouldPullSettingsFields;
            this.needsPushBack = needsPushBack;
            this.clearQuizHistoryFlagAfterMerge = clearQuizHistoryFlagAfterMerge;
        }
    }

    public static synchronized FirebaseSyncController getInstance() {
        if (instance == null) {
            instance = new FirebaseSyncController();
        }
        return instance;
    }

    private FirebaseSyncController() {
        FirebaseAuth a = null;
        FirebaseFirestore f = null;
        try {
            a = FirebaseAuth.getInstance();
            f = FirebaseFirestore.getInstance();
        } catch (Throwable ignored) {
        }
        auth = a;
        firestore = f;
    }

    public synchronized void init(Context context) {
        if (context != null && authSessionManager == null) {
            authSessionManager = new AuthSessionManager(context.getApplicationContext());
        }
    }

    public synchronized AuthSessionManager getAuthSessionManager(Context context) {
        init(context);
        return authSessionManager;
    }

    private synchronized boolean canSyncPushForUid(String uid) {
        if (uid == null || uid.trim().isEmpty()) {
            return false;
        }
        if (authSessionManager == null) {
            return false;
        }
        return AuthSessionManager.canSyncPushForUid(authSessionManager.getLocalOwnerUid(), uid);
    }

    private static void safeLogError(String message, Throwable error) {
        try {
            if (error != null) {
                Log.e(TAG, message, error);
            } else {
                Log.e(TAG, message);
            }
        } catch (Throwable ignored) {
            // Ignored in pure JVM unit tests
        }
    }

    public boolean isLoggedIn() {
        return auth != null && auth.getCurrentUser() != null;
    }

    public FirebaseUser getCurrentUser() {
        return auth != null ? auth.getCurrentUser() : null;
    }

    public String getCurrentUid() {
        if (auth == null) return null;
        FirebaseUser user = auth.getCurrentUser();
        return user != null ? user.getUid() : null;
    }

    public void signIn(String email, String password, AuthCallback callback) {
        if (email == null || email.trim().isEmpty() || password == null || password.trim().isEmpty()) {
            if (callback != null) callback.onError("Vui lòng nhập Email và Mật khẩu!");
            return;
        }
        auth.signInWithEmailAndPassword(email.trim(), password)
                .addOnSuccessListener(authResult -> {
                    if (callback != null) callback.onSuccess(authResult.getUser());
                })
                .addOnFailureListener(e -> {
                    if (callback != null) callback.onError(e.getLocalizedMessage());
                });
    }

    public void signUp(String email, String password, AuthCallback callback) {
        if (email == null || email.trim().isEmpty() || password == null || password.trim().isEmpty()) {
            if (callback != null) callback.onError("Vui lòng nhập Email và Mật khẩu!");
            return;
        }
        auth.createUserWithEmailAndPassword(email.trim(), password)
                .addOnSuccessListener(authResult -> {
                    if (callback != null) callback.onSuccess(authResult.getUser());
                })
                .addOnFailureListener(e -> {
                    if (callback != null) callback.onError(e.getLocalizedMessage());
                });
    }

    public GoogleSignInClient getGoogleSignInClient(Context context) {
        if (googleSignInClient == null && context != null) {
            String defaultWebClientId = context.getString(R.string.default_web_client_id);
            GoogleSignInOptions gso = new GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
                    .requestIdToken(defaultWebClientId)
                    .requestEmail()
                    .build();
            googleSignInClient = GoogleSignIn.getClient(context.getApplicationContext(), gso);
        }
        return googleSignInClient;
    }

    public void signInWithGoogleIdToken(String idToken, AuthCallback callback) {
        if (idToken == null || idToken.trim().isEmpty()) {
            if (callback != null) callback.onError("ID Token từ Google không hợp lệ!");
            return;
        }
        AuthCredential credential = GoogleAuthProvider.getCredential(idToken.trim(), null);
        auth.signInWithCredential(credential)
                .addOnSuccessListener(authResult -> {
                    if (callback != null) callback.onSuccess(authResult.getUser());
                })
                .addOnFailureListener(e -> {
                    if (callback != null) callback.onError(e.getLocalizedMessage());
                });
    }

    public void signOut() {
        if (auth != null) {
            auth.signOut();
        }
        if (googleSignInClient != null) {
            googleSignInClient.signOut();
        }
    }

    public void signOut(Context context) {
        init(context);
        if (auth != null) {
            auth.signOut();
        }
        if (googleSignInClient == null && context != null) {
            getGoogleSignInClient(context);
        }
        if (googleSignInClient != null) {
            googleSignInClient.signOut();
        }
    }

    public boolean isSyncing() {
        return isSyncing.get();
    }

    /**
     * Sinh khóa tài liệu ổn định theo nội dung (topicId + word chuẩn hóa) bằng SHA-256
     * để tránh xung đột khóa chính tự tăng cục bộ giữa nhiều thiết bị trên Firestore.
     */
    public static String buildCustomVocabDocKey(int topicId, String word) {
        if (word == null) return null;
        String normalizedWord = word.trim().toLowerCase(Locale.ROOT);
        if (normalizedWord.isEmpty()) return null;

        String rawKey = topicId + "_" + normalizedWord;
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(rawKey.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(hash.length * 2);
            for (byte b : hash) {
                String part = Integer.toHexString(0xff & b);
                if (part.length() == 1) hex.append('0');
                hex.append(part);
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException e) {
            return Integer.toHexString(rawKey.hashCode()) + "_" + rawKey.length();
        }
    }

    private Task<Void> buildPushVocabStateTask(String uid, VocabEntity vocab, LearningProgressEntity progress) {
        Map<String, Object> data = new HashMap<>();
        data.put("vocabId", vocab.getId());
        data.put("topicId", vocab.getTopicId());
        data.put("isLearned", vocab.isLearned());
        data.put("isFavorite", vocab.isFavorite());
        data.put("status", progress != null ? progress.getStatus() : "LEARNING");
        data.put("correctCount", progress != null ? progress.getCorrectCount() : 0);
        data.put("wrongCount", progress != null ? progress.getWrongCount() : 0);
        data.put("nextReview", progress != null ? progress.getNextReview() : 0L);
        data.put("updatedAt", System.currentTimeMillis());

        String stateDocId = String.valueOf(vocab.getId());
        if (vocab.isCustom()) {
            String docKey = buildCustomVocabDocKey(vocab.getTopicId(), vocab.getWord());
            if (docKey != null) {
                stateDocId = docKey;
                data.put("docKey", docKey);
                data.put("word", vocab.getWord().trim());
                data.put("wordType", vocab.getWordType());
                data.put("level", vocab.getLevel());
            }
        }

        final String finalStateDocId = stateDocId;
        return firestore.collection("users").document(uid)
                .collection("vocab_states").document(finalStateDocId)
                .set(data, SetOptions.merge())
                .addOnFailureListener(e -> safeLogError("pushVocabState failed for doc=" + finalStateDocId, e));
    }

    /**
     * PUSH: Đẩy trạng thái học (isLearned, isFavorite, tiến độ SRS) của từ vựng lên Firestore.
     */
    public void pushVocabState(VocabEntity vocab, LearningProgressEntity progress) {
        if (firestore == null || vocab == null) return;
        String uid = getCurrentUid();
        if (!canSyncPushForUid(uid)) return;
        buildPushVocabStateTask(uid, vocab, progress);
    }

    private Task<Void> buildPushCustomVocabTask(String uid, VocabEntity vocab) {
        String docKey = buildCustomVocabDocKey(vocab.getTopicId(), vocab.getWord());
        if (docKey == null) return null;

        Map<String, Object> data = new HashMap<>();
        data.put("docKey", docKey);
        data.put("vocabId", vocab.getId());
        data.put("topicId", vocab.getTopicId());
        data.put("word", vocab.getWord().trim());
        data.put("phonetic", vocab.getPhonetic());
        data.put("meaning", vocab.getMeaning());
        data.put("example", vocab.getExample());
        data.put("exampleMeaning", vocab.getExampleMeaning());
        data.put("wordType", vocab.getWordType());
        data.put("level", vocab.getLevel());
        data.put("isLearned", vocab.isLearned());
        data.put("isFavorite", vocab.isFavorite());
        data.put("updatedAt", System.currentTimeMillis());

        return firestore.collection("users").document(uid)
                .collection("custom_vocabs").document(docKey)
                .set(data, SetOptions.merge())
                .addOnFailureListener(e -> safeLogError("pushCustomVocab failed for docKey=" + docKey, e));
    }

    /**
     * PUSH: Đẩy từ vựng tự thêm thủ công lên Firestore với docKey ổn định theo nội dung.
     */
    public void pushCustomVocab(VocabEntity vocab) {
        if (firestore == null || vocab == null || !vocab.isCustom()) return;
        String uid = getCurrentUid();
        if (!canSyncPushForUid(uid)) return;
        buildPushCustomVocabTask(uid, vocab);
    }

    /**
     * DELETE: Xóa từ vựng tự thêm thủ công khỏi Firestore theo docKey ổn định.
     */
    public void deleteCustomVocabOnCloud(VocabEntity vocab) {
        if (firestore == null || vocab == null || !vocab.isCustom()) return;
        String uid = getCurrentUid();
        if (!canSyncPushForUid(uid)) return;

        String docKey = buildCustomVocabDocKey(vocab.getTopicId(), vocab.getWord());
        if (docKey == null) return;

        DocumentReference userDoc = firestore.collection("users").document(uid);
        userDoc.collection("custom_vocabs").document(docKey).delete()
                .addOnFailureListener(e -> safeLogError("deleteCustomVocab failed for docKey=" + docKey, e));
        userDoc.collection("vocab_states").document(docKey).delete()
                .addOnFailureListener(e -> safeLogError("deleteVocabState failed for docKey=" + docKey, e));
    }

    private Task<Void> buildPushQuizResultTask(String uid, String quizName, Integer topicId, int totalQuestions, int score, int correctAnswers, long completedAt) {
        Map<String, Object> data = new HashMap<>();
        data.put("quizName", quizName);
        data.put("topicId", topicId != null ? topicId : 0);
        data.put("totalQuestions", totalQuestions);
        data.put("score", score);
        data.put("correctAnswers", correctAnswers);
        data.put("completedAt", completedAt);

        return firestore.collection("users").document(uid)
                .collection("quiz_results").document(String.valueOf(completedAt))
                .set(data, SetOptions.merge())
                .addOnFailureListener(e -> safeLogError("pushQuizResult failed for completedAt=" + completedAt, e));
    }

    /**
     * PUSH: Đẩy kết quả làm bài kiểm tra Quiz lên Firestore.
     */
    public void pushQuizResult(String quizName, Integer topicId, int totalQuestions, int score, int correctAnswers, long completedAt) {
        if (firestore == null) return;
        String uid = getCurrentUid();
        if (!canSyncPushForUid(uid)) return;
        buildPushQuizResultTask(uid, quizName, topicId, totalQuestions, score, correctAnswers, completedAt);
    }

    /**
     * PUSH: Đẩy cài đặt học tập hằng ngày lên Firestore kèm {@code todayDate} và {@code updatedAt}.
     */
    public void pushDailySettings(DailyProgressManager manager) {
        pushDailySettingsTask(manager);
    }

    public Task<Void> pushDailySettingsTask(DailyProgressManager manager) {
        if (firestore == null || manager == null) return null;
        String uid = getCurrentUid();
        if (!canSyncPushForUid(uid)) return null;

        long updatedAt = manager.getSettingsUpdatedAt();
        if (updatedAt <= 0L) {
            updatedAt = System.currentTimeMillis();
            manager.setSettingsUpdatedAt(updatedAt);
        }

        Map<String, Object> data = new HashMap<>();
        data.put("dailyGoal", manager.getDailyGoal());
        data.put("todayDate", manager.getTodayDate());
        data.put("todayWordsCount", manager.getTodayWordsCount());
        data.put("totalQuizCompleted", manager.getTotalQuizCompleted());
        data.put("ttsLocale", manager.getTtsLocale());
        data.put("ttsSpeed", manager.getTtsSpeed());
        data.put("reminderHour", manager.getReminderHour());
        data.put("reminderMinute", manager.getReminderMinute());
        data.put("reminderEnabled", manager.isReminderEnabled());
        data.put("updatedAt", updatedAt);

        return firestore.collection("users").document(uid)
                .collection("settings").document("daily_settings")
                .set(data, SetOptions.merge())
                .addOnFailureListener(e -> safeLogError("pushDailySettings failed for uid=" + uid, e));
    }

    /**
     * Wipe toàn bộ dữ liệu cá nhân cục bộ trong 1 Transaction (dùng khi đăng xuất hoặc đổi tài khoản).
     */
    public void resetLocalUserData(Context context, DailyProgressManager manager) {
        if (context == null) return;
        Context appContext = context.getApplicationContext() != null ? context.getApplicationContext() : context;
        AppDatabase db = AppDatabase.getInstance(appContext);
        db.runInTransaction(() -> {
            db.learningProgressDao().clearAllProgress();
            db.quizResultDao().clearAllResults();
            db.quizDao().clearAllQuizzes();
            db.vocabDao().deleteAllCustomVocabs();
            db.vocabDao().resetAllVocabStates();
            db.topicDao().resetAllTopicLearnedCounts();
            db.topicDao().updateAllTopicsTotalCount();
        });
        if (manager != null) {
            manager.resetToDefaults();
        }
    }

    public void resetLocalUserDataAsync(Context context, DailyProgressManager manager, Runnable onComplete) {
        if (context == null) {
            if (onComplete != null) {
                if (mainHandler != null) mainHandler.post(onComplete);
                else onComplete.run();
            }
            return;
        }
        init(context);
        AppDatabase.getDbExecutor().execute(() -> {
            resetLocalUserData(context, manager);
            if (onComplete != null) {
                if (mainHandler != null) mainHandler.post(onComplete);
                else onComplete.run();
            }
        });
    }

    /**
     * PUSH ALL: Đẩy toàn bộ dữ liệu cục bộ (custom vocabs, vocab states, quiz results, daily settings)
     * lên Cloud Firestore sau khi gộp dữ liệu Guest vào tài khoản.
     */
    public void pushAllLocalToCloud(Context context, DailyProgressManager manager, SyncCallback callback) {
        if (context == null) {
            notifySyncError(callback, "Thiếu context để đẩy dữ liệu!");
            return;
        }
        init(context);
        String uid = getCurrentUid();
        if (firestore == null || !canSyncPushForUid(uid)) {
            notifySyncError(callback, "Phiên tài khoản không hợp lệ để đẩy dữ liệu lên Cloud!");
            return;
        }

        Context appContext = context.getApplicationContext() != null ? context.getApplicationContext() : context;
        AppDatabase.getDbExecutor().execute(() -> {
            try {
                AppDatabase db = AppDatabase.getInstance(appContext);
                List<Task<?>> tasks = new ArrayList<>();

                List<LearningProgressEntity> allProgress = db.learningProgressDao().getAllProgress();
                Map<Integer, LearningProgressEntity> progressByVocabId = new HashMap<>();
                if (allProgress != null) {
                    for (LearningProgressEntity lp : allProgress) {
                        progressByVocabId.put(lp.getVocabularyId(), lp);
                    }
                }

                Set<Integer> pushedCustomIds = new HashSet<>();
                List<VocabEntity> customVocabs = db.vocabDao().getCustomVocabs();
                if (customVocabs != null) {
                    for (VocabEntity customVocab : customVocabs) {
                        pushedCustomIds.add(customVocab.getId());
                        Task<Void> customTask = buildPushCustomVocabTask(uid, customVocab);
                        if (customTask != null) tasks.add(customTask);
                        tasks.add(buildPushVocabStateTask(uid, customVocab, progressByVocabId.get(customVocab.getId())));
                    }
                }

                List<VocabEntity> modifiedVocabs = db.vocabDao().getModifiedVocabs();
                Set<Integer> pushedStateIds = new HashSet<>(pushedCustomIds);
                if (modifiedVocabs != null) {
                    for (VocabEntity v : modifiedVocabs) {
                        if (pushedStateIds.add(v.getId())) {
                            tasks.add(buildPushVocabStateTask(uid, v, progressByVocabId.get(v.getId())));
                        }
                    }
                }
                if (allProgress != null) {
                    for (LearningProgressEntity lp : allProgress) {
                        if (pushedStateIds.add(lp.getVocabularyId())) {
                            VocabEntity v = db.vocabDao().getVocabById(lp.getVocabularyId());
                            if (v != null) {
                                tasks.add(buildPushVocabStateTask(uid, v, lp));
                            }
                        }
                    }
                }

                List<QuizEntity> quizzes = db.quizDao().getAllQuizzes();
                Map<Integer, QuizEntity> quizMap = new HashMap<>();
                if (quizzes != null) {
                    for (QuizEntity q : quizzes) {
                        quizMap.put(q.getQuizId(), q);
                    }
                }
                List<QuizResultEntity> results = db.quizResultDao().getAllResults();
                if (results != null) {
                    for (QuizResultEntity r : results) {
                        QuizEntity q = quizMap.get(r.getQuizId());
                        String qName = q != null && q.getQuizName() != null ? q.getQuizName() : "Bài kiểm tra";
                        Integer qTopicId = q != null ? q.getTopicId() : null;
                        int totalQ = q != null ? q.getTotalQuestions() : 10;
                        tasks.add(buildPushQuizResultTask(uid, qName, qTopicId, totalQ, r.getScore(), r.getCorrectAnswers(), r.getCompletedAt()));
                    }
                }

                Task<Void> settingsTask = pushDailySettingsTask(manager);
                if (settingsTask != null) {
                    tasks.add(settingsTask);
                }

                if (tasks.isEmpty()) {
                    notifySyncSuccess(callback);
                    return;
                }

                Tasks.whenAllComplete(tasks).addOnCompleteListener(allDone -> {
                    for (Task<?> task : tasks) {
                        if (!task.isSuccessful()) {
                            Exception ex = task.getException();
                            notifySyncError(callback, ex != null ? ex.getLocalizedMessage() : "Đẩy dữ liệu lên Cloud thất bại.");
                            return;
                        }
                    }
                    notifySyncSuccess(callback);
                });
            } catch (Exception e) {
                safeLogError("pushAllLocalToCloud error", e);
                notifySyncError(callback, e.getLocalizedMessage());
            }
        });
    }

    /**
     * PULL & MERGE: Tải toàn bộ dữ liệu từ Cloud Firestore về và gộp (Merge) an toàn vào Room Database cục bộ.
     */
    public void syncAllFromCloud(Context context, DailyProgressManager manager, SyncCallback callback) {
        if (context == null) {
            notifySyncError(callback, "Thiếu context để đồng bộ dữ liệu!");
            return;
        }
        init(context);
        String uid = getCurrentUid();
        if (uid == null) {
            notifySyncError(callback, "Bạn chưa đăng nhập tài khoản!");
            return;
        }
        if (firestore == null) {
            notifySyncError(callback, "Không thể kết nối Cloud Firestore!");
            return;
        }
        if (!isSyncing.compareAndSet(false, true)) {
            return;
        }

        Context appContext = context.getApplicationContext() != null ? context.getApplicationContext() : context;
        DocumentReference userDoc = firestore.collection("users").document(uid);

        Task<QuerySnapshot> customVocabsTask = userDoc.collection("custom_vocabs").get();
        Task<QuerySnapshot> vocabStatesTask = userDoc.collection("vocab_states").get();
        Task<QuerySnapshot> quizResultsTask = userDoc.collection("quiz_results").get();
        Task<DocumentSnapshot> settingsTask = userDoc.collection("settings").document("daily_settings").get();

        Tasks.whenAllComplete(customVocabsTask, vocabStatesTask, quizResultsTask, settingsTask)
                .addOnCompleteListener(allTask -> {
                    Exception firstFailure = findFirstTaskException(
                            customVocabsTask, vocabStatesTask, quizResultsTask, settingsTask);
                    if (firstFailure != null) {
                        isSyncing.set(false);
                        notifySyncError(callback, firstFailure.getLocalizedMessage());
                        return;
                    }

                    QuerySnapshot customSnapshots = customVocabsTask.getResult();
                    QuerySnapshot stateSnapshots = vocabStatesTask.getResult();
                    QuerySnapshot resultSnapshots = quizResultsTask.getResult();
                    DocumentSnapshot settingsDoc = settingsTask.getResult();

                    try {
                        AppDatabase.getDbExecutor().execute(() -> {
                            try {
                                mergeDailySettings(appContext, manager, settingsDoc);

                                AppDatabase db = AppDatabase.getInstance(appContext);
                                db.runInTransaction(() -> {
                                    mergeCustomVocabs(db, customSnapshots);
                                    mergeVocabStates(db, stateSnapshots);
                                    mergeQuizResults(db, resultSnapshots);
                                });

                                isSyncing.set(false);
                                notifySyncSuccess(callback);
                            } catch (Exception e) {
                                isSyncing.set(false);
                                notifySyncError(callback, e.getLocalizedMessage());
                            }
                        });
                    } catch (RejectedExecutionException e) {
                        isSyncing.set(false);
                        notifySyncError(callback, e.getLocalizedMessage());
                    }
                });
    }

    private void mergeCustomVocabs(AppDatabase db, QuerySnapshot customSnapshots) {
        if (customSnapshots == null) return;
        Set<Integer> affectedTopicIds = new HashSet<>();

        for (DocumentSnapshot doc : customSnapshots.getDocuments()) {
            String rawWord = doc.getString("word");
            if (rawWord == null || rawWord.trim().isEmpty()) continue;

            String word = rawWord.trim();
            Long tIdL = getLongCompat(doc, "topicId");
            int tId = (tIdL != null && tIdL > 0) ? tIdL.intValue() : 1;
            String phonetic = doc.getString("phonetic");
            String meaning = doc.getString("meaning");
            if (meaning == null) meaning = "";
            String example = doc.getString("example");
            String exampleMeaning = doc.getString("exampleMeaning");
            String wordType = doc.getString("wordType");
            String level = doc.getString("level");
            boolean isLearned = Boolean.TRUE.equals(doc.getBoolean("isLearned"));
            boolean isFavorite = Boolean.TRUE.equals(doc.getBoolean("isFavorite"));

            mergeSingleCustomVocab(db, tId, word, phonetic, meaning, example, exampleMeaning, wordType, level, isLearned, isFavorite);
            affectedTopicIds.add(tId);
        }

        for (int topicId : affectedTopicIds) {
            db.topicDao().updateTopicTotalCount(topicId);
            db.topicDao().updateTopicLearnedCount(topicId);
        }
    }

    static VocabEntity mergeCustomVocabFields(
            VocabEntity existing,
            int topicId,
            String word,
            String phonetic,
            String meaning,
            String example,
            String exampleMeaning,
            String wordType,
            String level,
            boolean isLearned,
            boolean isFavorite) {
        if (existing != null) {
            if (!existing.isCustom()) {
                // Built-in word: never overwrite base meaning or set isCustom = true
                existing.setLearned(existing.isLearned() || isLearned);
                existing.setFavorite(isFavorite);
                return existing;
            }
            existing.setPhonetic(phonetic);
            existing.setMeaning(meaning != null ? meaning : "");
            existing.setExample(example);
            existing.setExampleMeaning(exampleMeaning);
            if (wordType != null && !wordType.trim().isEmpty()) existing.setWordType(wordType);
            if (level != null && !level.trim().isEmpty()) existing.setLevel(level);
            existing.setLearned(existing.isLearned() || isLearned);
            existing.setFavorite(isFavorite);
            existing.setCustom(true);
            return existing;
        }
        VocabEntity customVocab = new VocabEntity(
                topicId, word, phonetic, meaning != null ? meaning : "", example, exampleMeaning, isLearned, isFavorite);
        customVocab.setId(0);
        customVocab.setCustom(true);
        if (wordType != null && !wordType.trim().isEmpty()) customVocab.setWordType(wordType);
        if (level != null && !level.trim().isEmpty()) customVocab.setLevel(level);
        return customVocab;
    }

    private void mergeSingleCustomVocab(
            AppDatabase db,
            int tId,
            String word,
            String phonetic,
            String meaning,
            String example,
            String exampleMeaning,
            String wordType,
            String level,
            boolean isLearned,
            boolean isFavorite) {
        VocabEntity existing = db.vocabDao().findByTopicAndWord(tId, word);
        VocabEntity merged = mergeCustomVocabFields(
                existing, tId, word, phonetic, meaning, example, exampleMeaning, wordType, level, isLearned, isFavorite);
        if (existing != null) {
            db.vocabDao().updateVocab(merged);
        } else {
            db.vocabDao().insertVocab(merged);
        }
    }

    private void mergeVocabStates(AppDatabase db, QuerySnapshot stateSnapshots) {
        if (stateSnapshots == null) return;
        Set<Integer> affectedTopicIds = new HashSet<>();

        for (DocumentSnapshot doc : stateSnapshots.getDocuments()) {
            Long vIdL = getLongCompat(doc, "vocabId");
            Long tIdL = getLongCompat(doc, "topicId");
            int tId = (tIdL != null && tIdL > 0) ? tIdL.intValue() : 1;
            String word = doc.getString("word");

            int targetVocabId = -1;
            if (word != null && !word.trim().isEmpty()) {
                VocabEntity matched = db.vocabDao().findByTopicAndWord(tId, word.trim());
                if (matched != null) {
                    targetVocabId = matched.getId();
                }
            } else if (vIdL != null && vIdL.intValue() > 0) {
                targetVocabId = vIdL.intValue();
            }
            if (targetVocabId <= 0) continue;

            VocabEntity localVocab = db.vocabDao().getVocabById(targetVocabId);
            if (localVocab == null) continue;

            boolean isLearned = Boolean.TRUE.equals(doc.getBoolean("isLearned"));
            boolean isFavorite = Boolean.TRUE.equals(doc.getBoolean("isFavorite"));
            String status = doc.getString("status");
            Long correctL = getLongCompat(doc, "correctCount");
            Long wrongL = getLongCompat(doc, "wrongCount");
            Long nextReviewL = getLongCompat(doc, "nextReview");
            int correctCount = correctL != null ? correctL.intValue() : 0;
            int wrongCount = wrongL != null ? wrongL.intValue() : 0;
            long nextReview = nextReviewL != null ? nextReviewL : 0L;

            boolean mergedLearned = localVocab.isLearned() || isLearned;

            db.vocabDao().updateLearnedStatus(targetVocabId, mergedLearned);
            db.vocabDao().updateFavoriteStatus(targetVocabId, isFavorite);
            affectedTopicIds.add(localVocab.getTopicId() > 0 ? localVocab.getTopicId() : tId);

            if (status != null) {
                LearningProgressEntity localProgress = db.learningProgressDao().getProgressByVocabId(targetVocabId);
                int cloudAttempts = correctCount + wrongCount;
                int localAttempts = localProgress != null ? (localProgress.getCorrectCount() + localProgress.getWrongCount()) : 0;

                if (localProgress == null || cloudAttempts >= localAttempts) {
                    LearningProgressEntity progress = new LearningProgressEntity(
                            targetVocabId, status, correctCount, wrongCount, nextReview);
                    db.learningProgressDao().insertProgress(progress);
                }
            }
        }

        for (int topicId : affectedTopicIds) {
            db.topicDao().updateTopicLearnedCount(topicId);
        }
    }

    private void mergeQuizResults(AppDatabase db, QuerySnapshot resultSnapshots) {
        if (resultSnapshots == null) return;
        for (DocumentSnapshot doc : resultSnapshots.getDocuments()) {
            Long completedAtL = getLongCompat(doc, "completedAt");
            if (completedAtL == null) {
                try {
                    completedAtL = Long.parseLong(doc.getId());
                } catch (NumberFormatException ignored) {
                    continue;
                }
            }
            long completedAt = completedAtL;
            if (db.quizResultDao().countByCompletedAt(completedAt) > 0) {
                continue;
            }

            String qName = doc.getString("quizName");
            if (qName == null || qName.trim().isEmpty()) {
                qName = "Bài kiểm tra";
            }
            Long tIdL = getLongCompat(doc, "topicId");
            Integer tId = (tIdL != null && tIdL > 0) ? tIdL.intValue() : null;
            Long totalQL = getLongCompat(doc, "totalQuestions");
            Long scoreL = getLongCompat(doc, "score");
            Long correctAL = getLongCompat(doc, "correctAnswers");
            int totalQ = totalQL != null ? totalQL.intValue() : 10;
            int score = scoreL != null ? scoreL.intValue() : 0;
            int correctA = correctAL != null ? correctAL.intValue() : 0;

            QuizEntity quiz = new QuizEntity(qName, tId, totalQ);
            long qId = db.quizDao().insertQuiz(quiz);
            QuizResultEntity qResult = new QuizResultEntity((int) qId, score, correctA, completedAt);
            db.quizResultDao().insertResult(qResult);
        }
    }

    private void mergeDailySettings(Context context, DailyProgressManager manager, DocumentSnapshot settingsDoc) {
        if (manager == null) return;

        long localUpdatedAt = manager.getSettingsUpdatedAt();
        boolean exists = settingsDoc != null && settingsDoc.exists();
        Long updatedAtL = exists ? getLongCompat(settingsDoc, "updatedAt") : null;
        long cloudUpdatedAt = updatedAtL != null ? updatedAtL : 0L;

        String cloudTodayDate = exists ? settingsDoc.getString("todayDate") : null;
        Long todayWordsL = exists ? getLongCompat(settingsDoc, "todayWordsCount") : null;
        Long totalQuizL = exists ? getLongCompat(settingsDoc, "totalQuizCompleted") : null;
        int cloudToday = (todayWordsL != null && todayWordsL >= 0) ? todayWordsL.intValue() : 0;
        int cloudTotalQuiz = (totalQuizL != null && totalQuizL >= 0) ? totalQuizL.intValue() : 0;

        DailySettingsMergeDecision decision = evaluateDailySettingsMerge(
                exists,
                cloudUpdatedAt,
                localUpdatedAt,
                manager.getTodayDate(),
                cloudTodayDate,
                manager.getTodayWordsCount(),
                cloudToday,
                manager.getTotalQuizCompleted(),
                cloudTotalQuiz,
                manager.getQuizHistoryClearedAt()
        );

        if (decision.shouldPullSettingsFields) {
            Long goalL = getLongCompat(settingsDoc, "dailyGoal");
            String locale = settingsDoc.getString("ttsLocale");
            Double speedD = getDoubleCompat(settingsDoc, "ttsSpeed");
            Long reminderHourL = getLongCompat(settingsDoc, "reminderHour");
            Long reminderMinuteL = getLongCompat(settingsDoc, "reminderMinute");
            Boolean reminderEnabledB = settingsDoc.getBoolean("reminderEnabled");

            applySettingsFields(
                    manager,
                    goalL != null ? goalL.intValue() : null,
                    locale,
                    speedD != null ? speedD.floatValue() : null,
                    reminderHourL != null ? reminderHourL.intValue() : null,
                    reminderMinuteL != null ? reminderMinuteL.intValue() : null,
                    reminderEnabledB,
                    () -> ReminderScheduler.scheduleDailyReminder(
                            context, manager.getReminderHour(), manager.getReminderMinute()),
                    () -> ReminderScheduler.cancelReminder(context)
            );
        }

        if (manager.getTodayWordsCount() != decision.mergedTodayWords) {
            manager.setTodayWordsCount(decision.mergedTodayWords);
        }
        if (manager.getTotalQuizCompleted() != decision.mergedTotalQuiz) {
            manager.setTotalQuizCompleted(decision.mergedTotalQuiz);
        }

        if (decision.needsPushBack) {
            long pushedTimestamp = Math.max(System.currentTimeMillis(), Math.max(localUpdatedAt, cloudUpdatedAt) + 1L);
            manager.setSettingsUpdatedAt(pushedTimestamp);
            if (decision.clearQuizHistoryFlagAfterMerge) {
                manager.clearQuizHistoryClearedFlag();
            }
            pushDailySettings(manager);
        } else if (decision.shouldPullSettingsFields) {
            manager.setSettingsUpdatedAt(cloudUpdatedAt);
        }
    }

    static DailySettingsMergeDecision evaluateDailySettingsMerge(
            boolean cloudExists,
            long cloudUpdatedAt,
            long localUpdatedAt,
            String localTodayDate,
            String cloudTodayDate,
            int localTodayWords,
            int cloudTodayWords,
            int localTotalQuiz,
            int cloudTotalQuiz,
            long quizHistoryClearedAt) {

        int safeLocalToday = Math.max(0, localTodayWords);
        int safeCloudToday = Math.max(0, cloudTodayWords);
        int safeLocalQuiz = Math.max(0, localTotalQuiz);
        int safeCloudQuiz = Math.max(0, cloudTotalQuiz);

        boolean sameToday = localTodayDate != null && localTodayDate.equals(cloudTodayDate);
        int mergedToday = (cloudExists && sameToday)
                ? Math.max(safeLocalToday, safeCloudToday)
                : safeLocalToday;

        boolean recentlyClearedHistory = quizHistoryClearedAt > 0L && quizHistoryClearedAt >= cloudUpdatedAt;
        int mergedTotalQuiz = recentlyClearedHistory
                ? safeLocalQuiz
                : (cloudExists ? Math.max(safeLocalQuiz, safeCloudQuiz) : safeLocalQuiz);

        boolean shouldPullSettingsFields = shouldPullSettings(cloudExists, cloudUpdatedAt, localUpdatedAt);

        boolean localSettingsNewer = cloudExists && localUpdatedAt > cloudUpdatedAt;
        boolean todayDiffersFromCloud = cloudExists && (sameToday
                ? mergedToday > safeCloudToday
                : (mergedToday > 0 || safeCloudToday > 0));
        boolean quizDiffersFromCloud = cloudExists && (recentlyClearedHistory
                ? (mergedTotalQuiz != safeCloudQuiz)
                : (mergedTotalQuiz > safeCloudQuiz));

        boolean needsPushBack = !cloudExists || localSettingsNewer || todayDiffersFromCloud || quizDiffersFromCloud;

        return new DailySettingsMergeDecision(
                mergedToday,
                mergedTotalQuiz,
                shouldPullSettingsFields,
                needsPushBack,
                recentlyClearedHistory
        );
    }

    private static void applySettingsFields(
            DailyProgressManager manager,
            Integer dailyGoal,
            String ttsLocale,
            Float ttsSpeed,
            Integer reminderHour,
            Integer reminderMinute,
            Boolean reminderEnabled,
            Runnable onReminderEnabled,
            Runnable onReminderDisabled) {
        if (manager == null) return;

        if (dailyGoal != null && dailyGoal > 0) {
            manager.setDailyGoal(dailyGoal);
        }
        if (ttsLocale != null && !ttsLocale.trim().isEmpty()) {
            manager.setTtsLocale(ttsLocale);
        }
        if (ttsSpeed != null && ttsSpeed > 0f) {
            manager.setTtsSpeed(ttsSpeed);
        }
        if (reminderHour != null || reminderMinute != null || reminderEnabled != null) {
            int hour = reminderHour != null ? reminderHour : manager.getReminderHour();
            int minute = reminderMinute != null ? reminderMinute : manager.getReminderMinute();
            boolean enabled = reminderEnabled != null ? reminderEnabled : manager.isReminderEnabled();
            manager.setReminderTime(hour, minute, enabled);
            if (enabled) {
                if (onReminderEnabled != null) onReminderEnabled.run();
            } else {
                if (onReminderDisabled != null) onReminderDisabled.run();
            }
        }
    }

    static boolean shouldPullSettings(boolean cloudExists, long cloudUpdatedAt, long localUpdatedAt) {
        return cloudExists && cloudUpdatedAt > localUpdatedAt;
    }

    static boolean shouldPushSettings(boolean cloudExists, long cloudUpdatedAt, long localUpdatedAt) {
        return !cloudExists || localUpdatedAt > cloudUpdatedAt;
    }

    static void applyCloudSettings(
            DailyProgressManager manager,
            Integer dailyGoal,
            String ttsLocale,
            Float ttsSpeed,
            String cloudTodayDate,
            Integer todayWordsCount,
            Integer totalQuizCompleted,
            Integer reminderHour,
            Integer reminderMinute,
            Boolean reminderEnabled,
            long cloudUpdatedAt,
            Runnable onReminderEnabled,
            Runnable onReminderDisabled
    ) {
        if (manager == null) return;

        applySettingsFields(
                manager,
                dailyGoal,
                ttsLocale,
                ttsSpeed,
                reminderHour,
                reminderMinute,
                reminderEnabled,
                onReminderEnabled,
                onReminderDisabled
        );
        if (todayWordsCount != null && todayWordsCount >= 0
                && manager.getTodayDate().equals(cloudTodayDate)) {
            int mergedTodayWords = Math.max(manager.getTodayWordsCount(), todayWordsCount);
            manager.setTodayWordsCount(mergedTodayWords);
        }
        if (totalQuizCompleted != null && totalQuizCompleted >= 0) {
            int mergedTotalQuiz = Math.max(manager.getTotalQuizCompleted(), totalQuizCompleted);
            manager.setTotalQuizCompleted(mergedTotalQuiz);
        }
        manager.setSettingsUpdatedAt(cloudUpdatedAt);
    }

    private static Long getLongCompat(DocumentSnapshot doc, String field) {
        Object val = doc.get(field);
        if (val instanceof Number) {
            return ((Number) val).longValue();
        }
        return null;
    }

    private static Double getDoubleCompat(DocumentSnapshot doc, String field) {
        Object val = doc.get(field);
        if (val instanceof Number) {
            return ((Number) val).doubleValue();
        }
        return null;
    }

    private static Exception findFirstTaskException(Task<?>... tasks) {
        for (Task<?> task : tasks) {
            if (task == null) {
                return new IllegalStateException("Task đồng bộ không hợp lệ.");
            }
            if (!task.isSuccessful()) {
                Exception ex = task.getException();
                return ex != null ? ex : new IllegalStateException("Tác vụ đồng bộ bị hủy hoặc thất bại.");
            }
        }
        return null;
    }

    private void notifySyncSuccess(SyncCallback callback) {
        if (callback == null) return;
        if (mainHandler != null) {
            mainHandler.post(callback::onSuccess);
        } else {
            callback.onSuccess();
        }
    }

    private void notifySyncError(SyncCallback callback, String message) {
        if (callback == null) return;
        String safeMessage = (message != null && !message.trim().isEmpty())
                ? message
                : "Đã xảy ra lỗi khi đồng bộ dữ liệu.";
        if (mainHandler != null) {
            mainHandler.post(() -> callback.onError(safeMessage));
        } else {
            callback.onError(safeMessage);
        }
    }
}
