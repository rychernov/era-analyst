(ns metabase.era-guardian.current-user
  "Текущий пользователь в SQL-вопросах ERA Analyst.

  Зарезервированные переменные native-запроса `{{era_user_login}}` и `{{era_user_email}}` получают значения
  на сервере, перед подстановкой параметров (см. патч `parameters/substitute-parameters`):

  - `era_user_login` — логин ERA Guardian (`preferred_username`), сохраняется в `login_attributes`
    пользователя под ключом `era_login` при каждом входе через ERA Guardian;
  - `era_user_email` — email пользователя Metabase (из ERA Guardian, в нижнем регистре).

  Значения от клиента для этих переменных не принимаются: параметр с такой целью отклоняется с ошибкой,
  значение по умолчанию в описании переменной заменяется. Значения подставляются как параметры
  подготовленного запроса и входят в ключ кеша, потому что кеш считается по уже собранному запросу.

  Без пользователя (публичная ссылка, встраивание, выполнение без сеанса) запрос с такими переменными
  отклоняется. Подписки и алерты выполняются от имени создателя и получают его значения."
  (:require
   [clojure.string :as str]
   [metabase.api.common :as api]
   [metabase.lib.core :as lib]
   [metabase.lib.parameters :as lib.parameters]
   [metabase.lib.walk :as lib.walk]
   [metabase.query-processor.error-type :as qp.error-type]
   [metabase.util.i18n :refer [tru]]
   [metabase.util.log :as log]
   [toucan2.core :as t2]))

(set! *warn-on-reflection* true)

(def login-tag
  "Переменная SQL с логином ERA Guardian текущего пользователя."
  "era_user_login")

(def email-tag
  "Переменная SQL с email текущего пользователя."
  "era_user_email")

(def reserved-tags
  "Зарезервированные имена переменных SQL."
  #{login-tag email-tag})

(def login-attribute
  "Ключ в `core_user.login_attributes`, где хранится логин ERA Guardian."
  "era_login")

(defn reserved-tag?
  "Зарезервировано ли имя переменной SQL."
  [tag-name]
  (contains? reserved-tags tag-name))

;;; ------------------------------------------------ вход: сохранение логина ------------------------------------------

(defn login-from-claims
  "Логин ERA Guardian из утверждений ID-токена (`preferred_username`) или nil."
  [claims]
  (let [v (get claims "preferred_username")]
    (when (and (string? v) (not (str/blank? v)))
      (str/trim v))))

(defn save-login!
  "Сохраняет логин ERA Guardian пользователя в `login_attributes` (ключ `era_login`), не трогая другие атрибуты.
  Вызывается при каждом входе через ERA Guardian."
  [user-id claims]
  (when-let [login (login-from-claims claims)]
    (let [attrs (or (t2/select-one-fn :login_attributes [:model/User :login_attributes] :id user-id) {})]
      (when (not= login (get attrs login-attribute))
        (t2/update! :model/User user-id {:login_attributes (assoc attrs login-attribute login)})
        (log/infof "ERA Guardian: пользователь %d, логин %s сохранён для переменной {{%s}}" user-id login login-tag)))))

;;; -------------------------------------------- запрос: подстановка значений -----------------------------------------

(defn- stage-reserved-tags
  "Имена зарезервированных переменных, объявленных в native-стадии."
  [stage]
  (when (lib/native-stage? stage)
    (into #{} (comp (map :name) (filter reserved-tag?)) (:template-tags stage))))

(defn query-reserved-tags
  "Все зарезервированные переменные, объявленные в запросе (во всех стадиях, включая стадии исходных вопросов)."
  [query]
  (let [found (volatile! #{})]
    (lib.walk/walk-stages query (fn [_query _path stage]
                                  (vswap! found into (stage-reserved-tags stage))
                                  nil))
    @found))

(defn- query-tag-ids
  "id переменной -> имя для всех переменных запроса: цель параметра может ссылаться на переменную по id."
  [query]
  (let [ids (volatile! {})]
    (lib.walk/walk-stages query (fn [_query _path stage]
                                  (when (lib/native-stage? stage)
                                    (doseq [{:keys [id name]} (:template-tags stage)
                                            :when id]
                                      (vswap! ids assoc id name)))
                                  nil))
    @ids))

(defn- param-tag-name [tag-ids param]
  (when-let [target (:target param)]
    (when-let [name-or-id (lib.parameters/parameter-target-template-tag-name target)]
      (get tag-ids name-or-id name-or-id))))

(def ^:private no-user-contexts
  "Контексты выполнения без пользователя ERA Analyst: публичные ссылки и встраивание."
  #{:public-action-execute :public-dashboard :public-question
    :public-csv-download :public-xlsx-download :public-json-download
    :embedded-dashboard :embedded-question
    :embedded-csv-download :embedded-xlsx-download :embedded-json-download})

(defn- fail! [message data]
  (throw (ex-info message (merge {:type qp.error-type/invalid-query, :status-code 400} data))))

(defn- current-user-values
  "Значения зарезервированных переменных для текущего пользователя. `tags` — какие переменные нужны."
  [query tags]
  (let [context (get-in query [:info :context])]
    (when (contains? no-user-contexts context)
      (fail! (tru "This question uses the current user (era_user_login or era_user_email variables) and does not work via a public link or embedding. Open it in ERA Analyst after signing in via ERA Guardian.")
             ;; тип с show-in-embeds?: публичные ссылки и встраивание показывают это сообщение,
             ;; а не общее «An error occurred while running the query.»
             {:type        qp.error-type/unsupported-feature
              :era/context context}))
    (let [user-id api/*current-user-id*
          user    (when user-id
                    (t2/select-one [:model/User :id :email :login_attributes] :id user-id))]
      (when-not user
        (fail! (tru "This question uses the current user (era_user_login or era_user_email variables) and runs only for a signed-in ERA Analyst user.")
               {:era/context context}))
      (let [login (get (:login_attributes user) login-attribute)]
        (when (and (contains? tags login-tag) (str/blank? login))
          (fail! (tru "The ERA Guardian login of the current user is not known yet: sign out and sign in to ERA Analyst via ERA Guardian once, then run the question again.")
                 {:era/user-id user-id}))
        {login-tag login
         email-tag (:email user)}))))

(defn- reject-client-values!
  "Отклоняет параметры от клиента, нацеленные на зарезервированные переменные."
  [tag-ids params]
  (when-let [bad (seq (filter #(reserved-tag? (param-tag-name tag-ids %)) params))]
    (fail! (tru "The era_user_login and era_user_email variables are filled in by ERA Analyst for the current user; their values cannot be passed in a request.")
           {:type                    qp.error-type/invalid-parameter
            :era/rejected-parameters (mapv #(param-tag-name tag-ids %) bad)})))

(defn- fill-stage
  [values tag-ids stage]
  (if-not (seq (stage-reserved-tags stage))
    stage
    (do
      (reject-client-values! tag-ids (:parameters stage))
      (update stage :template-tags
              (fn [tags]
                (mapv (fn [{tag-name :name, :as tag}]
                        (if (reserved-tag? tag-name)
                          (-> tag
                              (dissoc :widget-type :dimension :options)
                              (assoc :type :text
                                     :required true
                                     :default (get values tag-name)))
                          tag))
                      tags))))))

(defn substitute-current-user
  "Подставляет значения текущего пользователя в зарезервированные переменные запроса. Запросы без этих переменных
  возвращаются без изменений (и без обращения к БД)."
  [query]
  (let [tags (query-reserved-tags query)]
    (if (empty? tags)
      query
      (let [tag-ids (query-tag-ids query)]
        (reject-client-values! tag-ids (:parameters query))
        (let [values (current-user-values query tags)]
          (lib.walk/walk-stages query (fn [_query _path stage]
                                        (fill-stage values tag-ids stage))))))))
