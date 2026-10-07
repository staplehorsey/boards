(ns template.builtin.data.strategy
  "Built-in templates for thinking something through: SWOT, lean canvas, matrices, empathy and decisions.
  Data (see template.builtin.build); the layouts and the words are our own."
  (:require [template.builtin.kit :refer [sticky tip section label title box link table in stickies column]]))

(def templates
  [{:key :swot
    :name "SWOT analysis"
    :description "Strengths and weaknesses inside, opportunities and threats outside. A 2 by 2 for taking stock before a plan."
    :tags [:strategy :popular :planning :product-docs]
    :objects (concat
              [(title 0 -90 900 "SWOT analysis")]
              [(section :s 0 0 520 420 "Strengths" :green)
               (section :w 560 0 520 420 "Weaknesses" :pale-red)
               (section :o 0 460 520 420 "Opportunities" :blue)
               (section :t 560 460 520 420 "Threats" :orange)]
              (in :s [(sticky 40 60 "What do we do better than others?" :green)])
              (in :w [(sticky 40 60 "Where do we fall short?" :pale-red)])
              (in :o [(sticky 40 60 "What could we use in the market?" :blue)])
              (in :t [(sticky 40 60 "What could hurt us?" :orange)])
              [(label -30 180 30 "Inside" :s :center) (label -30 640 30 "Outside" :s :center)]
              [(tip 1120 0 "Be specific: a note per fact, with a number if you have one.")])}

   {:key :lean-canvas
    :name "Lean canvas"
    :description "Nine boxes to describe a business idea on one page: problem, customers, solution, value, channels, costs, revenue, measures and your edge."
    :tags [:strategy :popular :planning :product-docs]
    :objects (concat
              [(title 0 -90 900 "Lean canvas")]
              [(section :problem 0 0 360 520 "Problem") (section :solution 380 0 360 250 "Solution")
               (section :metrics 380 270 360 250 "Key metrics") (section :uvp 760 0 360 520 "Unique value" :blue)
               (section :edge 1140 0 360 250 "Unfair advantage") (section :channels 1140 270 360 250 "Channels")
               (section :segments 1520 0 360 520 "Customer segments" :purple)
               (section :cost 0 540 940 280 "Cost structure" :pale-red)
               (section :revenue 960 540 920 280 "Revenue streams" :green)]
              (in :problem [(sticky 40 60 "Top three problems" :yellow)])
              (in :solution [(sticky 40 50 "Top three features" :green)])
              (in :metrics [(sticky 40 50 "Numbers that show it works" :orange)])
              (in :edge [(sticky 40 50 "What cannot be copied easily" :purple)])
              (in :channels [(sticky 40 50 "How you reach customers" :whimsy-blue)])
              (in :cost [(sticky 40 60 "Fixed and variable costs" :pale-red)])
              (in :revenue [(sticky 40 60 "Where the money comes from" :green)])
              (in :uvp [(sticky 40 60 "One clear sentence on why you are different" :blue)])
              (in :segments [(sticky 40 60 "Who has the problem? Early adopters first" :purple)]))}

   {:key :eisenhower
    :name "Eisenhower matrix"
    :description "Sort tasks by urgent and important: do now, schedule, hand off or drop."
    :tags [:planning :strategy :popular :project-management]
    :objects (concat
              [(title 0 -90 900 "Eisenhower matrix")]
              [(label 180 -30 420 "Urgent" :m :center) (label 640 -30 420 "Not urgent" :m :center)
               (label 0 200 160 "Important" :m :right) (label 0 650 160 "Not important" :m :right)
               (section :do 180 20 420 420 "Do now" :pale-red) (section :plan 640 20 420 420 "Schedule" :green)
               (section :hand 180 480 420 420 "Hand off" :orange) (section :drop 640 480 420 420 "Drop" :light-gray)]
              (in :do [(sticky 40 60 "Fix the outage" :pale-red)])
              (in :plan [(sticky 40 60 "Plan the quarter" :green)])
              (in :hand [(sticky 40 60 "Book the room" :orange)])
              (in :drop [(sticky 40 60 "Reply to every email at once" :light-gray)]))}

   {:key :matrix-2x2
    :name "2x2 prioritization matrix"
    :description "Place ideas by effort and impact to see the quick wins, the big bets and the things to leave."
    :tags [:strategy :planning :whiteboarding :brainstorming]
    :objects (concat
              [(title 0 -90 900 "Effort and impact")
               (label 180 -30 860 "Effort: low to high" :m :center)
               (label 0 400 160 "Impact: low to high" :m :right)]
              [(section :q1 180 20 420 400 "Quick wins" :green) (section :q2 640 20 420 400 "Big bets" :blue)
               (section :q3 180 460 420 400 "Maybe later" :light-gray) (section :q4 640 460 420 400 "Money pits" :pale-red)]
              (in :q1 [(sticky 40 60 "Idea" :green)]) (in :q2 [(sticky 40 60 "Idea" :blue)])
              [(tip 1120 0 "Drag each idea to where you think it belongs. Argue about the placement, not the idea.")])}

   {:key :pros-and-cons
    :name "Pros and cons"
    :description "Weigh a decision: the good and the bad side by side, and a place to write what you chose."
    :tags [:strategy :brainstorming :getting-started]
    :objects (concat
              [(title 0 -90 900 "Pros and cons")
               (box :decision :rect 0 0 920 100 "The decision: ..." :blue)]
              [(section :pro 0 140 440 560 "Pros" :green) (section :con 480 140 440 560 "Cons" :pale-red)
               (section :choice 0 740 920 200 "What we chose and why" :yellow)]
              (in :pro (column 40 60 160 [["A reason in favour" :green]]))
              (in :con (column 40 60 160 [["A reason against" :pale-red]])))}

   {:key :decision-matrix
    :name "Decision matrix"
    :description "Score each option against the things that matter, weight them and add up the result."
    :tags [:strategy :planning :product-docs]
    :objects [(title 0 -90 900 "Decision matrix")
              (table 0 0 [220 140 140 140 140]
                     [["Criterion (weight)" "Option A" "Option B" "Option C" "Option D"]
                      ["Cost (3)" "" "" "" ""] ["Speed (2)" "" "" "" ""] ["Risk (3)" "" "" "" ""]
                      ["Fit with plan (2)" "" "" "" ""] ["Total" "" "" "" ""]])
              (tip 0 280 "Score each from 1 to 5, multiply by the weight and add up each column. Treat the total as a start for the talk.")]}

   {:key :empathy-map
    :name "Empathy map"
    :description "See a customer from the inside: what they say, think, do and feel, and what hurts or helps."
    :tags [:research :brainstorming :product-docs :popular]
    :objects (concat
              [(box :who :ellipse 460 340 300 200 "Who are we mapping?" :blue)]
              [(section :says 0 0 640 320 "Says" :yellow) (section :thinks 680 0 640 320 "Thinks" :purple)
               (section :does 0 560 640 320 "Does" :green) (section :feels 680 560 640 320 "Feels" :orange)
               (section :pains 0 920 640 260 "Pains" :pale-red) (section :gains 680 920 640 260 "Gains" :green)]
              (in :says [(sticky 40 60 "A quote from an interview" :yellow)])
              (in :thinks [(sticky 40 60 "What worries them?" :purple)])
              (in :does [(sticky 40 60 "What do they do today?" :green)])
              (in :feels [(sticky 40 60 "How does it feel?" :orange)]))}

   {:key :affinity-diagram
    :name "Affinity diagram"
    :description "Turn a pile of notes into themes: dump what you found, group what belongs together and name the groups."
    :tags [:research :brainstorming :whiteboarding]
    :objects (concat
              [(section :pile 0 0 520 760 "Raw notes" :light-gray)]
              (in :pile (concat (stickies 40 60 220 ["Observation" "Quote" "Question"])
                                (stickies 40 220 220 [["Pain point" :pale-red] ["Idea" :green] ["Observation"]])))
              [(section :g1 580 0 420 360 "Theme one" :blue) (section :g2 1020 0 420 360 "Theme two" :green)
               (section :g3 580 400 420 360 "Theme three" :purple) (section :g4 1020 400 420 360 "Theme four" :orange)]
              [(tip 1500 0 "Move one note at a time, in silence at first. Name each theme with a sentence, not a word.")])}

   {:key :stakeholder-map
    :name "Stakeholder map"
    :description "Place the people who care about a project by how much influence and how much interest they have."
    :tags [:project-management :strategy :planning]
    :objects (concat
              [(title 0 -90 900 "Stakeholder map")
               (label 360 -20 800 "Interest: low to high" :m :center)
               (label -150 380 130 "Influence: low to high" :m :right)]
              [(section :keep 380 20 400 380 "Keep satisfied" :orange) (section :manage 800 20 400 380 "Manage closely" :pale-red)
               (section :monitor 380 420 400 380 "Monitor" :light-gray) (section :inform 800 420 400 380 "Keep informed" :blue)]
              (in :manage [(sticky 40 60 "Sponsor" :pale-red)])
              (in :inform [(sticky 40 60 "Users" :blue)])
              (in :keep [(sticky 40 60 "Finance" :orange)]))}])
