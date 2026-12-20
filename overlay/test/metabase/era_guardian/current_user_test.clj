(ns metabase.era-guardian.current-user-test
  "Переменные текущего пользователя {{era_user_login}} и {{era_user_email}} в SQL-вопросах."
  (:require
   [clojure.test :refer :all]
   [metabase.era-guardian.current-user :as era.current-user]
   [metabase.query-processor :as qp]
   [metabase.query-processor.card :as qp.card]
   [metabase.query-processor.compile :as qp.compile]
   [metabase.query-processor.error-type :as qp.error-type]
   [metabase.query-processor.preprocess :as qp.preprocess]
   [metabase.query-processor.util :as qp.util]
   [metabase.request.core :as request]
   [metabase.test :as mt]
   [metabase.util :as u]
   [toucan2.core :as t2]))

(set! *warn-on-reflection* true)

(defn- tag [tag-name]
  {:id           (str "id-" tag-name)
   :name         tag-name
   :display-name tag-name
   :type         :text})

(defn- user-query
  "SQL-вопрос с обеими переменными и (необязательно) параметрами запроса."
  ([] (user-query nil))
  ([parameters]
   (cond-> (mt/native-query
            {:query         "SELECT {{era_user_login}} AS login, {{era_user_email}} AS email"
             :template-tags {"era_user_login" (tag "era_user_login")
                             "era_user_email" (tag "era_user_email")}})
     parameters (assoc :parameters parameters))))

(defn- rows [query]
  (mt/rows (qp/process-query query)))

(defn- error-message [query]
  (try
    (qp/process-query query)
    nil
    (catch clojure.lang.ExceptionInfo e
      (ex-message e))))

(defn- do-with-users
  "Пользователи ERA Guardian: ivanov и petrov (логин сохранён) и sidorov (ещё не входил после обновления)."
  [f]
  (mt/with-temp [:model/User ivanov  {:email            "ivanov@corp.example.com"
                                      :login_attributes {"era_login" "IIvanov"}}
                 :model/User petrov  {:email            "petrov@corp.example.com"
                                      :login_attributes {"era_login" "PPetrov"}}
                 :model/User sidorov {:email "sidorov@corp.example.com"}]
    (f {:ivanov ivanov :petrov petrov :sidorov sidorov})))

(deftest reserved-tags-test
  (is (era.current-user/reserved-tag? "era_user_login"))
  (is (era.current-user/reserved-tag? "era_user_email"))
  (is (not (era.current-user/reserved-tag? "era_user")))
  (is (not (era.current-user/reserved-tag? nil))))

(deftest substitute-test
  (mt/test-driver :h2
    (do-with-users
     (fn [{:keys [ivanov petrov]}]
      (testing "каждый пользователь получает свой логин и email"
        (is (= [["IIvanov" "ivanov@corp.example.com"]]
               (request/with-current-user (:id ivanov) (rows (user-query)))))
        (is (= [["PPetrov" "petrov@corp.example.com"]]
               (request/with-current-user (:id petrov) (rows (user-query))))))
      (testing "значения уходят параметрами подготовленного запроса, а не текстом SQL"
        (let [compiled (request/with-current-user (:id ivanov) (qp.compile/compile (user-query)))]
          (is (= ["IIvanov" "ivanov@corp.example.com"] (:params compiled)))
          (is (not (re-find #"IIvanov" (:query compiled))))))
      (testing "ключ кеша у двух пользователей разный"
        (let [hash-for (fn [user]
                         (request/with-current-user (:id user)
                           (vec (qp.util/query-hash (qp.preprocess/preprocess (user-query))))))]
          (is (not= (hash-for ivanov) (hash-for petrov)))
          (is (= (hash-for ivanov) (hash-for ivanov)))))
      (testing "значение по умолчанию в описании переменной заменяется"
        (let [query (assoc-in (user-query) [:native :template-tags "era_user_login" :default] "PPetrov")]
          (is (= [["IIvanov" "ivanov@corp.example.com"]]
                 (request/with-current-user (:id ivanov) (rows query))))))))))

(deftest reject-client-values-test
  (mt/test-driver :h2
    (do-with-users
     (fn [{:keys [ivanov]}]
      (testing "параметр от клиента для зарезервированной переменной отклоняется (по имени и по id)"
        (doseq [target [[:variable [:template-tag "era_user_login"]]
                        [:variable [:template-tag {:id "id-era_user_login"}]]
                        [:variable [:template-tag "era_user_email"]]]]
          (testing (pr-str target)
            (is (re-find #"cannot be passed in a request"
                         (str (request/with-current-user (:id ivanov)
                                (error-message (user-query [{:type   :category
                                                             :target target
                                                             :value  "PPetrov"}])))))))))))))

(deftest no-user-test
  (mt/test-driver :h2
    (do-with-users
     (fn [{:keys [ivanov sidorov]}]
      (testing "без пользователя — отказ"
        (is (re-find #"signed-in ERA Analyst user" (str (error-message (user-query))))))
      (testing "публичная ссылка и встраивание — отказ, даже если сеанс есть"
        (doseq [context [:public-question :public-dashboard :embedded-question :embedded-dashboard
                         :public-csv-download :embedded-xlsx-download]]
          (testing context
            (is (re-find #"public link or embedding"
                         (str (request/with-current-user (:id ivanov)
                                (error-message (assoc-in (user-query) [:info :context] context)))))))))
      (testing "тип ошибки публичной ссылки показывается во встраивании (не общее сообщение)"
        (let [data (request/with-current-user (:id ivanov)
                     (try (qp/process-query (assoc-in (user-query) [:info :context] :public-question))
                          nil
                          (catch clojure.lang.ExceptionInfo e
                            ;; QP оборачивает исключение; error_type ответа берётся из первопричины
                            (some #(when (:era/context (ex-data %)) (ex-data %))
                                  (u/full-exception-chain e)))))]
          (is (= :public-question (:era/context data)))
          (is (qp.error-type/show-in-embeds? (:type data)))))
      (testing "логин ещё не сохранён (не входил после обновления) — понятная ошибка"
        (is (re-find #"login of the current user is not known yet"
                     (str (request/with-current-user (:id sidorov) (error-message (user-query)))))))
      (testing "только email — работает и без сохранённого логина"
        (is (= [["sidorov@corp.example.com"]]
               (request/with-current-user (:id sidorov)
                 (rows (mt/native-query
                        {:query         "SELECT {{era_user_email}} AS email"
                         :template-tags {"era_user_email" (tag "era_user_email")}}))))))))))

(deftest unrelated-queries-untouched-test
  (mt/test-driver :h2
    (testing "запросы без переменных выполняются как раньше, в том числе без пользователя"
      (is (= [[1]] (rows (mt/native-query {:query "SELECT 1"})))))))

(deftest save-login-test
  (mt/with-temp [:model/User u {:email "ivanov@corp.example.com"
                                :login_attributes {"department" "IT"}}]
    (era.current-user/save-login! (:id u) {"preferred_username" " IIvanov "})
    (is (= {"department" "IT", "era_login" "IIvanov"}
           (t2/select-one-fn :login_attributes :model/User :id (:id u))))
    (testing "пустой preferred_username не стирает сохранённый логин"
      (era.current-user/save-login! (:id u) {"preferred_username" ""})
      (is (= "IIvanov" (get (t2/select-one-fn :login_attributes :model/User :id (:id u)) "era_login"))))))

(deftest card-parameters-test
  (testing "переменные текущего пользователя не становятся параметрами вопроса"
    (mt/with-temp [:model/Card card {:dataset_query
                                     (mt/native-query
                                      {:query         "SELECT {{era_user_login}}, {{x}}"
                                       :template-tags {"era_user_login" (tag "era_user_login")
                                                       "x"              (tag "x")}})}]
      (is (= ["x"] (map :slug (qp.card/template-tag-parameters card)))))))
