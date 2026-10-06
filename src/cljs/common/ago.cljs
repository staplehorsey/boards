(ns common.ago
  "How long ago a time was, as the comments and the inbox say it.")

(defn ago
  "\"moments ago\", \"3 minutes ago\", \"2 hours ago\", \"4 days ago\" for date `t`."
  [t]
  (let [ms (if (and t (.-getTime ^js t)) (- (js/Date.now) (.getTime ^js t)) 0)
        m (js/Math.floor (/ ms 60000))]
    (cond (< m 1) "moments ago"
          (< m 60) (str m (if (= m 1) " minute ago" " minutes ago"))
          (< m 1440) (let [h (js/Math.floor (/ m 60))] (str h (if (= h 1) " hour ago" " hours ago")))
          :else (let [d (js/Math.floor (/ m 1440))] (str d (if (= d 1) " day ago" " days ago"))))))
