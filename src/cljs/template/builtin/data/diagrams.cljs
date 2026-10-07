(ns template.builtin.data.diagrams
  "Built-in templates that are diagrams and maps: flowchart, org chart, mind map, story map, journey map,
  roadmap, swimlanes, architecture and a page wireframe. Data (see template.builtin.build); the layouts
  and the words are our own."
  (:require [template.builtin.kit :refer [sticky tip section label title box link straight table in
                                          stickies column]]))

(def templates
  [{:key :flowchart
    :name "Flowchart"
    :description "A decision flow from start to finish with steps, a decision and two ways out, joined by connectors."
    :tags [:diagrams :popular :product-docs :getting-started]
    :objects [(box :start :pill 300 0 200 80 "Start" :green)
              (box :step1 :rect 300 140 200 90 "Collect the request" :white)
              (box :ok :diamond 280 290 240 160 "Is it complete?" :yellow)
              (box :ask :rect 640 325 200 90 "Ask for the missing details" :white)
              (box :step2 :rect 300 510 200 90 "Do the work" :white)
              (box :end :pill 300 660 200 80 "Done" :green)
              (link :start :step1) (link :step1 :ok)
              (link :ok :step2 "Yes") (link :ok :ask "No")
              {:t :connector :from :ask :to :step1 :from-side :top :to-side :right :kind :elbow}
              (link :step2 :end)
              (tip 900 0 "Press S to draw a shape and drag from its edge to connect it. Change the shape in the bar above it.")]}

   {:key :org-chart
    :name "Org chart"
    :description "Who reports to whom: a leader, their teams and the people in them, laid out as a tree."
    :tags [:diagrams :popular :team-building :planning]
    :objects [(box :ceo :rect 500 0 220 90 "Name, Head of the company" :blue)
              (box :a :rect 100 190 220 90 "Name, Head of product" :white)
              (box :b :rect 500 190 220 90 "Name, Head of design" :white)
              (box :c :rect 900 190 220 90 "Name, Head of operations" :white)
              (box :a1 :rect 0 380 200 80 "Engineer" :light-gray)
              (box :a2 :rect 220 380 200 80 "Engineer" :light-gray)
              (box :b1 :rect 500 380 220 80 "Designer" :light-gray)
              (box :c1 :rect 900 380 220 80 "Coordinator" :light-gray)
              (link :ceo :a) (link :ceo :b) (link :ceo :c)
              (link :a :a1) (link :a :a2) (link :b :b1) (link :c :c1)]}

   {:key :mind-map
    :name "Mind map"
    :description "Start from a central idea and branch out to topics and details."
    :tags [:brainstorming :diagrams :popular :whiteboarding]
    :objects [(box :centre :ellipse 440 300 280 160 "Central idea" :blue)
              (box :a :rect 40 80 200 80 "Topic one" :green) (box :b :rect 460 0 200 80 "Topic two" :orange)
              (box :c :rect 900 80 200 80 "Topic three" :purple) (box :d :rect 40 560 200 80 "Topic four" :pale-red)
              (box :e :rect 460 640 200 80 "Topic five" :yellow) (box :f :rect 900 560 200 80 "Topic six" :whimsy-blue)
              (straight :centre :a) (straight :centre :b) (straight :centre :c)
              (straight :centre :d) (straight :centre :e) (straight :centre :f)
              (box :a1 :rect -240 20 200 70 "Detail" :light-gray) (straight :a :a1)
              (box :c1 :rect 1180 20 200 70 "Detail" :light-gray) (straight :c :c1)]}

   {:key :user-story-map
    :name "User story map"
    :description "Lay out what people do from left to right, break it into steps and slice the stories into releases."
    :tags [:product-docs :planning :project-management :popular]
    :objects (concat
              [(title 0 -90 900 "User story map")]
              [(section :act 0 0 1500 220 "Activities" :blue)]
              (in :act (stickies 40 50 280 [["Find a product" :blue] ["Check out" :blue] ["Get it delivered" :blue] ["Get help" :blue]]))
              [(section :steps 0 240 1500 220 "Steps" :purple)]
              (in :steps (stickies 40 50 280 [["Search" :purple] ["Add to basket" :purple] ["Pay" :purple] ["Track the order" :purple]]))
              [(section :r1 0 480 1500 260 "Release one" :green)
               (section :r2 0 760 1500 260 "Release two" :light-gray)]
              (in :r1 (stickies 40 60 280 ["As a shopper I can search by name" "As a shopper I can pay by card" "As a shopper I get a confirmation"]))
              (in :r2 (stickies 40 60 280 [["Filters" :light-gray] ["Saved baskets" :light-gray]])))}

   {:key :customer-journey
    :name "Customer journey map"
    :description "Follow a customer through the stages of using something: what they do, think and feel, and where you can help."
    :tags [:research :product-docs :diagrams :popular]
    :objects (concat
              [(title 0 -90 1000 "Customer journey")
               (table 0 0 [180 200 200 200 200 200]
                      [["" "Aware" "Consider" "Buy" "Use" "Share"]
                       ["Doing" "" "" "" "" ""] ["Thinking" "" "" "" "" ""] ["Feeling" "" "" "" "" ""]
                       ["Touchpoints" "" "" "" "" ""] ["Opportunities" "" "" "" "" ""]])
               (tip 0 260 "Fill each cell from an interview or a support ticket. Mark the lowest point of the journey and start there.")])}

   {:key :roadmap
    :name "Roadmap"
    :description "What is happening now, next and later, by area. Keep it to a page."
    :tags [:planning :project-management :product-docs :popular]
    :objects (concat
              [(title 0 -90 900 "Roadmap")
               (label 200 -20 400 "Now" :m :center) (label 640 -20 400 "Next" :m :center) (label 1080 -20 400 "Later" :m :center)]
              [(section :t1 0 20 1500 220 "Product" :blue) (section :t2 0 260 1500 220 "Growth" :green)
               (section :t3 0 500 1500 220 "Platform" :orange)]
              (in :t1 (stickies 200 40 440 [["Faster search" :blue] ["Team spaces" :blue] ["Mobile app" :blue]]))
              (in :t2 (stickies 200 40 440 [["Referral programme" :green] ["Pricing page tests" :green]]))
              (in :t3 (stickies 200 40 440 [["Single sign-on" :orange] ["Audit log" :orange]])))}

   {:key :swimlane-process
    :name "Swimlane process"
    :description "A process shown by who does each step: one lane for each person or team."
    :tags [:diagrams :product-docs :project-management]
    :objects (concat
              [(section :l1 0 0 1400 200 "Customer" :blue) (section :l2 0 260 1400 200 "Support" :green)
               (section :l3 0 520 1400 200 "Engineering" :orange)]
              [(assoc (box :a :pill 60 60 140 80 "Request" :white) :in :l1)]
              [(box :b :rect 320 320 180 90 "Triage" :white) (box :c :diamond 620 295 200 140 "Bug?" :yellow)
               (box :d :rect 640 580 160 90 "Fix" :white) (box :e :rect 960 320 180 90 "Reply" :white)
               (box :f :pill 1200 60 140 80 "Resolved" :green)
               (link :a :b) (link :b :c) (link :c :d "Yes") (link :c :e "No")
               {:t :connector :from :d :to :e :from-side :right :to-side :bottom :kind :elbow}
               (link :e :f)])}

   {:key :system-architecture
    :name "System architecture"
    :description "Clients, services and data stores and how they talk to each other."
    :tags [:diagrams :product-docs :getting-started]
    :objects [(section :clients 0 0 1200 200 "Clients" :blue)
              (box :web :rect 140 60 200 90 "Web app" :white)
              (box :mobile :rect 500 60 200 90 "Mobile app" :white)
              (box :api :rect 320 300 240 100 "API" :yellow)
              (box :auth :rect 40 300 200 100 "Sign-in" :white)
              (box :jobs :rect 700 300 200 100 "Background jobs" :white)
              (box :db :cylinder 320 520 240 150 "Database" :light-gray)
              (box :queue :cylinder 700 520 200 150 "Queue" :light-gray)
              (link :web :api) (link :mobile :api) (link :api :auth) (link :api :db) (link :api :jobs) (link :jobs :queue)]}

   {:key :wireframe-page
    :name "Web page wireframe"
    :description "A plain layout for a landing page: header, hero, three features and a footer. Change the labels and move the blocks."
    :tags [:wireframes :product-docs :getting-started]
    :objects [(box :browser :rect 0 0 1000 1060 "" :white :outline)
              (box :header :rect 20 20 960 70 "Logo      Product      Pricing      Sign in" :light-gray)
              (box :hero :rect 20 110 960 330 "A headline that says what it does" :silver)
              (box :cta :rect 380 360 240 56 "Get started" :blue)
              (box :f1 :rect 20 470 300 260 "Feature one" :light-gray)
              (box :f2 :rect 350 470 300 260 "Feature two" :light-gray)
              (box :f3 :rect 680 470 300 260 "Feature three" :light-gray)
              (box :quote :rect 20 760 960 140 "A customer quote" :white :outline)
              (box :footer :rect 20 930 960 100 "Links      Contact      Legal" :light-gray)]}])
