(ns template.builtin.data.team
  "Built-in templates for working with a team: retrospectives, brainstorming, planning and meetings.
  Data (see template.builtin.build for what a map can say); the layouts and the words are our own."
  (:require [template.builtin.kit :refer [sticky tip section label title box link straight table in
                                          stickies column]]))

(def templates
  [{:key :retro-start-stop-continue
    :name "Start, stop, continue retrospective"
    :description "Look back at the last sprint or project in three columns: what to start doing, what to stop and what to keep. Add a note each, then vote on what to act on."
    :tags [:retrospective :popular :team-building :meetings :planning]
    :objects (concat
              [(title 0 -90 900 "Start, stop, continue")]
              [(section :start 0 0 460 700 "Start" :green)
               (section :stop 500 0 460 700 "Stop" :pale-red)
               (section :continue 1000 0 460 700 "Continue" :blue)]
              (in :start [(sticky 40 60 "Short written updates before the weekly meeting" :green)
                          (sticky 250 60 "Pairing on the hardest tickets" :green)])
              (in :stop [(sticky 40 60 "Adding work in the middle of a sprint" :pale-red)
                         (sticky 250 60 "Meetings without an agenda" :pale-red)])
              (in :continue [(sticky 40 60 "Demos on Friday" :blue)
                             (sticky 250 60 "Thanking people in public" :blue)])
              [(tip 1500 0 "Give everyone five minutes to add notes on their own. Then read them out and group the ones that say the same.")
               (tip 1500 190 "Vote with the dot tool: each person gets three dots. Pick the top two to act on.")])}

   {:key :retro-mad-sad-glad
    :name "Mad, sad, glad retrospective"
    :description "A retrospective about feelings first, facts second. Sort what happened into what made people mad, sad and glad, then agree what to change."
    :tags [:retrospective :team-building :meetings]
    :objects (concat
              [(title 0 -90 900 "Mad, sad, glad")]
              [(section :mad 0 0 460 640 "Mad" :red)
               (section :sad 500 0 460 640 "Sad" :purple)
               (section :glad 1000 0 460 640 "Glad" :green)]
              (in :mad [(sticky 40 60 "The release slipped twice" :pale-red)])
              (in :sad [(sticky 40 60 "We lost a teammate to another project" :purple)])
              (in :glad [(sticky 40 60 "The new onboarding guide worked" :green)])
              [(section :act 0 700 1460 260 "What we will change" :light-gray)]
              (in :act (stickies 40 60 220 [["One change we will make this week" :yellow]
                                            ["Who owns it" :yellow]]))
              [(tip 1500 0 "Start with glad: it is easier to be honest about the rest once the room is warm.")])}

   {:key :retro-4ls
    :name "4Ls retrospective"
    :description "Liked, learned, lacked, longed for: four prompts that surface what went well, what people picked up and what was missing."
    :tags [:retrospective :meetings]
    :objects (concat
              [(title 0 -90 900 "4Ls: liked, learned, lacked, longed for")]
              [(section :liked 0 0 440 440 "Liked" :green)
               (section :learned 480 0 440 440 "Learned" :blue)
               (section :lacked 0 480 440 440 "Lacked" :orange)
               (section :longed 480 480 440 440 "Longed for" :purple)]
              (in :liked [(sticky 40 60 "The pace felt right" :green)])
              (in :learned [(sticky 40 60 "How to read the deploy logs" :blue)])
              (in :lacked [(sticky 40 60 "Clear owners for support rotas" :orange)])
              (in :longed [(sticky 40 60 "A day a month with no meetings" :purple)]))}

   {:key :brainstorm
    :name "Brainstorm"
    :description "Put the question in the middle, write every idea on a note, then group the notes that belong together and pick the ones to try."
    :tags [:brainstorming :popular :whiteboarding :getting-started]
    :objects (concat
              [(box :q :ellipse 400 280 360 220 "What could we do to ...?" :blue :fill)]
              (stickies 0 0 220 ["Idea one" "Idea two" "Idea three" "Idea four"])
              (stickies 0 560 220 [["Idea five" :green] ["Idea six" :green] ["Idea seven" :green] ["Idea eight" :green]])
              [(tip 1000 0 "Write one idea per note and do not judge yet. Quantity first.")
               (tip 1000 190 "Next, drag related notes together and give each group a name.")])}

   {:key :kanban
    :name "Kanban board"
    :description "Move work from left to right: to do, in progress, in review, done. Keep the work in progress column short."
    :tags [:project-management :popular :planning :getting-started]
    :objects (concat
              [(title 0 -90 900 "Kanban")]
              [(section :todo 0 0 340 720 "To do" :light-gray)
               (section :doing 380 0 340 720 "In progress" :blue)
               (section :review 760 0 340 720 "In review" :orange)
               (section :done 1140 0 340 720 "Done" :green)]
              (in :todo [(sticky 80 60 "Write the launch email" :yellow)
                         (sticky 80 220 "Fix the signup form" :yellow)
                         (sticky 80 380 "Plan next quarter" :yellow)])
              (in :doing [(sticky 80 60 "Design the new pricing page" :blue)])
              (in :review [(sticky 80 60 "Update the help centre" :orange)])
              (in :done [(sticky 80 60 "Ship the beta" :green)])
              [(tip 1520 0 "Limit how many notes can be in progress at once. A full column means finish something first.")])}

   {:key :sprint-planning
    :name "Sprint planning"
    :description "Set a goal, pick what fits in the sprint and see who has room. A backlog on the left, the sprint on the right."
    :tags [:planning :project-management :meetings]
    :objects (concat
              [(title 0 -90 900 "Sprint planning")]
              [(section :goal 0 0 1460 160 "Sprint goal" :blue)
               (section :backlog 0 200 500 700 "Backlog" :light-gray)
               (section :sprint 540 200 600 700 "This sprint" :green)
               (section :capacity 1180 200 280 700 "Capacity" :orange)]
              (in :goal [(label 40 60 1380 "Write the goal in one sentence anyone could repeat." :m :left)])
              (in :backlog (column 40 60 160 [["Story: invite teammates" :yellow] ["Story: export to PDF" :yellow] ["Bug: login loop" :pale-red]]))
              (in :sprint (column 40 60 160 [["Story: roles and permissions" :green]]))
              (in :capacity [(table 20 60 [120 120] [["Person" "Days"] ["Ana" "8"] ["Ben" "6"] ["Chi" "9"]])]))}

   {:key :weekly-planning
    :name "Weekly planning"
    :description "A column for each day plus a place for the week's top priorities and what is left over."
    :tags [:planning :getting-started :project-management]
    :objects (concat
              [(title 0 -90 900 "This week")]
              [(section :prio 0 0 1660 200 "Top three this week" :yellow)]
              (in :prio (stickies 40 50 260 ["Priority one" "Priority two" "Priority three"]))
              [(section :mon 0 240 320 600 "Mon") (section :tue 340 240 320 600 "Tue")
               (section :wed 680 240 320 600 "Wed") (section :thu 1020 240 320 600 "Thu")
               (section :fri 1360 240 300 600 "Fri")]
              (in :mon [(sticky 70 60 "Plan the week" :blue)])
              (in :fri [(sticky 60 60 "Review and tidy up" :green)])
              [(section :later 0 880 1660 220 "If there is time" :light-gray)])}

   {:key :project-kickoff
    :name "Project kickoff"
    :description "Get everyone on the same page at the start: why, what done looks like, who does what, the plan and the risks."
    :tags [:project-management :planning :meetings :popular]
    :objects (concat
              [(title 0 -90 1000 "Project kickoff")]
              [(section :why 0 0 520 340 "Why we are doing this" :blue)
               (section :done 560 0 520 340 "What done looks like" :green)
               (section :who 0 380 520 340 "Who does what" :purple)
               (section :when 560 380 520 340 "Key dates" :orange)
               (section :risks 1120 0 520 720 "Risks and open questions" :pale-red)]
              (in :why [(sticky 40 60 "The problem in a sentence" :blue)])
              (in :done [(sticky 40 60 "A measurable goal" :green)])
              (in :who [(table 20 60 [160 160 160] [["Area" "Owner" "Backup"] ["Design" "" ""] ["Build" "" ""] ["Launch" "" ""]])])
              (in :when [(table 20 60 [220 220] [["Milestone" "Date"] ["Kickoff" ""] ["First demo" ""] ["Launch" ""]])])
              (in :risks (column 40 60 160 [["What could stop us?" :pale-red] ["What do we not know yet?" :orange]])))}

   {:key :meeting-notes
    :name "Meeting notes"
    :description "Agenda, notes, decisions and action items with owners, on one board anyone can add to during the meeting."
    :tags [:meetings :getting-started :product-docs]
    :objects (concat
              [(title 0 -90 1000 "Meeting notes")
               (label 0 -40 900 "Date, attendees and facilitator" :m :left)]
              [(section :agenda 0 0 420 760 "Agenda" :blue)
               (section :notes 460 0 560 760 "Notes" :light-gray)
               (section :decisions 1060 0 440 340 "Decisions" :green)
               (section :actions 1060 380 440 380 "Action items" :orange)]
              (in :agenda (column 40 60 160 ["1. Updates" "2. Main topic" "3. Next steps"]))
              (in :notes [(sticky 40 60 "Capture what was said, not every word." :yellow)])
              (in :decisions [(sticky 40 60 "We decided to ..." :green)])
              (in :actions [(table 20 60 [220 110 90] [["Action" "Owner" "Due"] ["" "" ""] ["" "" ""] ["" "" ""]])]))}

   {:key :icebreakers
    :name "Icebreakers"
    :description "Questions to start a meeting or a workshop with. Everyone picks a card, answers it and adds their name to it."
    :tags [:team-building :meetings :getting-started :whiteboarding]
    :objects (concat
              [(title 0 -90 1000 "Icebreakers: pick one and answer it")]
              (stickies 0 0 220 [["What was the best thing you ate this week?" :yellow]
                                 ["What did you want to be when you were ten?" :green]
                                 ["Which app could you not live without?" :blue]
                                 ["What is a small win from this week?" :orange]])
              (stickies 0 180 220 [["Where would you go for a free week?" :purple]
                                   ["What is your best tip for focus?" :yellow]
                                   ["Which song gets you going?" :pale-red]
                                   ["What are you looking forward to?" :green]])
              [(tip 0 380 "Pick questions that anyone can answer without having to share anything personal.")])}

   {:key :getting-started
    :name "Getting started with Boards"
    :description "A short tour of a board: add notes, shapes and connectors, group things in sections and work with others."
    :tags [:getting-started :popular]
    :objects (concat
              [(title 0 -90 1000 "Welcome to your board")]
              [(sticky 0 0 "Double-click anywhere to add text, or press N for a sticky note" :yellow {:w 240 :h 160})
               (sticky 280 0 "Press S for a shape, then drag to draw it" :green {:w 240 :h 160})
               (sticky 560 0 "Drag from a shape's edge to connect it to another" :blue {:w 240 :h 160})
               (box :a :rect 0 260 200 100 "Draw" :white)
               (box :b :rect 320 260 200 100 "Connect" :white)
               (box :c :ellipse 640 260 200 100 "Share" :white)
               (link :a :b)
               (link :b :c)
               (section :s 0 440 840 320 "Sections keep things together" :light-gray)
               (sticky 40 70 "Drag notes into a section" :orange {:in :s :w 220 :h 140})
               (tip 900 0 "This is a tip: it guides whoever uses a template. Use without tips leaves them out.")])}])
