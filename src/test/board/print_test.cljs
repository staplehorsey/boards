(ns board.print-test
  (:require [board.print.state :as print]
            [cljs.test :refer [deftest is]]))

(deftest the-pictures-of-a-board-svg-are-found
  (let [markup (str "<svg><image xlink:href=\"/assets/a.png\"/><image href=\"/assets/a.png\"/>"
                    "<image xlink:href=\"data:image/png;base64,AAA\"/><use href=\"#clip\"/>"
                    "<image href=\"https://x.test/b.jpg\"/></svg>")]
    (is (= ["/assets/a.png" "https://x.test/b.jpg"] (print/picture-urls markup)))
    (is (= [] (print/picture-urls "<svg><rect/></svg>")))))
