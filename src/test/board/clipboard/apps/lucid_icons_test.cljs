(ns board.clipboard.apps.lucid-icons-test
  (:require [board.clipboard.apps.lucid.icons :as icons]
            [cljs.test :refer [deftest is]]))

(deftest recognizes-the-classes-of-icons
  (is (icons/icon-class? "ArchiMate3LocationIconBlock"))
  (is (icons/icon-class? "Image_network_database"))
  (is (icons/icon-class? "AmazonEC2AWS2019"))
  (is (not (icons/icon-class? "RectangleBlock")))
  (is (not (icons/icon-class? nil))))

(deftest classifies-a-vendors-class-by-its-name
  (is (= [:aws nil "AmazonEC2" "AmazonEC2"] (icons/classify "AmazonEC2AWS2019")))
  (is (= [:aws "Arch" "AmazonS3" "AmazonS3"] (icons/classify "ArchAmazonS3AWS2019")))
  (is (= [:azure nil "VirtualMachine" "VirtualMachine"] (icons/classify "VirtualMachineAzure2019")))
  (is (= [:clipart nil "database" "database"] (icons/classify "Image_network_database")))
  (is (nil? (icons/classify "RectangleBlock"))))

(deftest a-class-that-is-an-icon-is-the-icon-it-names
  (let [idx (icons/index ["map-pin" "database"])]
    (is (= {:icon-name "map-pin" :cloud? false} (icons/icon-of idx "ArchiMate3LocationIconBlock" nil)))
    (is (= {:icon-name "app" :cloud? false} (icons/icon-of (icons/index []) "ArchiMate3LocationIconBlock" nil)))))

(deftest generic-words-lead-to-generic-icons
  (let [idx (icons/index ["database" "server-rack"])]
    (is (= {:icon-name "database" :cloud? false} (icons/icon-of idx "Image_network_database" nil))))
  (is (= {:icon-name "app" :cloud? false :label "Database"} (icons/icon-of (icons/index []) "Image_network_database" nil))))

(deftest a-cloud-service-leads-to-the-providers-icon
  (let [idx (icons/index ["amazon-ec2" "amazon-simple-storage-service" "azure-virtual-machine"])]
    (is (= {:icon-name "amazon-ec2" :cloud? true} (icons/icon-of idx "AmazonEC2AWS2019" nil)))
    (is (= {:icon-name "azure-virtual-machine" :cloud? true} (icons/icon-of idx "VirtualMachineAzure2019" nil)))
    (is (= {:icon-name "amazon-simple-storage-service" :cloud? true} (icons/icon-of idx "ArchAmazonS3AWS2019" nil)))))

(deftest an-unknown-service-is-the-app-icon-with-its-name
  ;; The original cuts "on" off the end of a word, as it is for "Amazon".
  (is (= {:icon-name "app" :cloud? false :label "Amaz on EC 2"} (icons/icon-of (icons/index []) "AmazonEC2AWS2019" nil))))

(deftest a-name-is-words-with-a-capital
  (is (= "Virtual machine" (icons/label "virtual_machine")))
  (is (= "Cloud Storage" (icons/label "CloudStorage")))
  (is (nil? (icons/label ""))))
