(ns editor.code-block.languages
  "The languages of code blocks (what the Syntax Highlighting menu lists), apart from the menu.")

(def all
  "[syntax title] of the Syntax Highlighting menu, in its order: Auto (the
  language is guessed), Plain text (none), then the languages by name. The
  syntax is the name of the grammar the highlighter (board.text.syntax) has."
  [[:auto "Auto"] [:plain "Plain text"] [:bash "Bash"] [:basic "Basic"] [:c "C"] [:csharp "C#"] [:cpp "C++"]
   [:css "CSS"] [:clojure "Clojure"] [:dart "Dart"] [:dockerfile "Dockerfile"] [:elixir "Elixir"] [:go "Go"]
   [:graphql "GraphQL"] [:groovy "Groovy"] [:hcl "HCL"] [:html "HTML"] [:json "JSON"] [:java "Java"]
   [:javascript "JavaScript"] [:kotlin "Kotlin"] [:less "Less"] [:lua "Lua"] [:makefile "Makefile"]
   [:markdown "Markdown"] [:objectivec "Objective-C"] [:php "PHP"] [:perl "Perl"] [:powershell "PowerShell"]
   [:python "Python"] [:r "R"] [:regex "Regex"] [:ruby "Ruby"] [:rust "Rust"] [:scss "SCSS"] [:sql "SQL"]
   [:svg "SVG"] [:sass "Sass"] [:scala "Scala"] [:shell "Shell"] [:solidity "Solidity"] [:swift "Swift"]
   [:toml "TOML"] [:typescript "TypeScript"] [:vbnet "VB.NET"] [:xml "XML"] [:yaml "YAML"] [:zig "Zig"]])
