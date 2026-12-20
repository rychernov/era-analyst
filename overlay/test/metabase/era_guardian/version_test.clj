(ns metabase.era-guardian.version-test
  "0.13.0: версия ERA Analyst берётся из окружения при запуске, а не из образа."
  (:require
   [clojure.test :refer :all]
   [metabase.era-guardian.config :as era.config]))

(set! *warn-on-reflection* true)

(deftest era-version-from-env-test
  (testing "MB_ERA_VERSION задаёт версию"
    (binding [era.config/*env* {"MB_ERA_VERSION" "0.13.0-rc1"}]
      (is (= "0.13.0-rc1" (era.config/era-version))))
    (binding [era.config/*env* {"MB_ERA_VERSION" " 0.13.0 "}]
      (is (= "0.13.0" (era.config/era-version)))))
  (testing "без MB_ERA_VERSION версии нет (интерфейс покажет версию Metabase)"
    (binding [era.config/*env* {}]
      (is (nil? (era.config/era-version))))
    (binding [era.config/*env* {"MB_ERA_VERSION" "  "}]
      (is (nil? (era.config/era-version))))))
