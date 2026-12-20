(ns metabase.era-guardian.groups
  "Сопоставление групп ERA Guardian с группами Metabase.

  Маппинг задаётся в MB_ERA_OIDC_GROUP_MAPPINGS (см. [[metabase.era-guardian.config/parse-group-mappings]]).
  Целевое имя \"Administrators\" означает встроенную группу администраторов Metabase, остальные группы
  создаются при первом входе пользователя, которому они положены. При каждом входе членство пользователя
  во всех группах из маппинга приводится к составу его групп в Guardian; группы, которых нет в маппинге,
  не трогаются."
  (:require
   [clojure.string :as str]
   [metabase.era-guardian.config :as era.config]
   [metabase.permissions.core :as perms]
   [metabase.sso.core :as sso]
   [metabase.util.log :as log]
   [toucan2.core :as t2]))

(set! *warn-on-reflection* true)

(defn claim-groups
  "Группы пользователя из утверждения `claim` ID-токена: строка, список строк или отсутствует.
  Возвращает множество нормализованных имён."
  [claims claim]
  (let [v (get claims claim)]
    (into #{}
          (keep era.config/normalize-group-name)
          (cond
            (string? v)     (str/split v #",")
            (sequential? v) (filter string? v)
            :else           nil))))

(defn resolve-targets
  "Целевые группы Metabase для набора групп Guardian.
  Возвращает {:targets #{имена} :admin? bool :matched #{группы Guardian, нашедшиеся в маппинге}}."
  [mappings user-groups]
  (let [matched (into #{} (filter #(contains? mappings %)) user-groups)
        targets (into #{} (mapcat mappings) matched)]
    {:matched matched
     :targets targets
     :admin?  (contains? targets era.config/admin-target)}))

(defn all-targets
  "Все целевые группы Metabase из маппинга."
  [mappings]
  (into #{} (mapcat val) mappings))

(defn- ensure-group!
  "id группы Metabase с именем `group-name`, создаёт её при отсутствии."
  [group-name]
  (if (= group-name era.config/admin-target)
    (:id (perms/admin-group))
    (or (t2/select-one-pk :model/PermissionsGroup :name group-name)
        (do (log/infof "ERA Guardian: создаю группу Metabase «%s»" group-name)
            (:id (t2/insert-returning-instance! :model/PermissionsGroup {:name group-name}))))))

(defn- existing-group-id [group-name]
  (if (= group-name era.config/admin-target)
    (:id (perms/admin-group))
    (t2/select-one-pk :model/PermissionsGroup :name group-name)))

(defn sync-user-groups!
  "Приводит членство пользователя `user-id` в группах из маппинга к `targets`."
  [user-id mappings targets]
  (let [new-ids    (into #{} (map ensure-group!) targets)
        mapped-ids (into new-ids (keep existing-group-id) (all-targets mappings))]
    (log/infof "ERA Guardian: пользователь %d, группы Metabase: %s" user-id (pr-str (sort targets)))
    (sso/sync-group-memberships! user-id new-ids mapped-ids)))
