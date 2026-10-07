//! The default task fields config: what the original's server gives a task
//! container (its `:config`), which turns the custom fields of the tasks on:
//! a Status with six options and the person fields Lead and Member.
//!
//! Original: the default config at main.js:505646 (`mgn`, `kgn`, `lgn`).
//! A field is `{:id :type :label {:text} :options {option-id {:id :label
//! {:color :icon :text} :state}} :default-value :fallback-value}`; a task keeps
//! its values in `:fields {field-id value}`. The client (task.state.fields)
//! reads and writes the same data.

use serde_json::{json, Value};
use std::collections::HashMap;

pub const STATUS_ID: &str = "6249b236-8200-49e9-ace8-482195362bd0";
pub const LEAD_ID: &str = "67b6d8fd-b431-4753-a567-e85a6438fe99";
pub const MEMBER_ID: &str = "95f49438-78fe-4830-90ff-5341201ee47d";
/// New tasks start here (the status's `:default-value`).
pub const DEFAULT_STATUS: &str = "658656a2-2c75-41f7-9080-2d08361a9d4a";
/// A task whose option is gone shows this one (`:fallback-value`).
pub const FALLBACK_STATUS: &str = "dda07e8e-f6a6-40e1-bc5b-d5123b3014fe";

/// The status options: (id, color, icon, text, state).
const STATUSES: [(&str, &str, &str, &str, &str); 6] = [
    ("658656a2-2c75-41f7-9080-2d08361a9d4a", "silver", "menu-square", "Early ideas", "unstarted"),
    ("4b6ff705-8a27-4e6f-b597-f82965b7d61b", "purple", "pencil", "Being written", "unstarted"),
    ("c9824670-a34a-4df7-b382-b8232ae81a2c", "dark-green", "e-check", "Ready to build", "unstarted"),
    ("dda07e8e-f6a6-40e1-bc5b-d5123b3014fe", "purple", "bars", "Active", "started"),
    ("9661fe55-235e-4e9f-b096-64344584cd52", "green", "check-simple", "Done", "done"),
    ("426ea77a-205c-4998-ab30-60fd3eaa51d7", "red", "ban", "Cancelled", "done"),
];

/// The `:config` of a new task container, as plain JSON (keywords as `":x"`
/// strings, as `transit::encode` takes it).
pub fn default_config() -> Value {
    let options: serde_json::Map<String, Value> = STATUSES
        .iter()
        .map(|(id, color, icon, text, state)| {
            (id.to_string(), json!({ ":id": id, ":label": { ":color": format!(":{color}"), ":icon": icon, ":text": text }, ":state": format!(":{state}") }))
        })
        .collect();
    json!({ ":fields": {
        STATUS_ID: { ":id": STATUS_ID, ":type": ":status", ":label": { ":text": "Status" },
                     ":fallback-value": FALLBACK_STATUS, ":default-value": DEFAULT_STATUS, ":options": options },
        LEAD_ID: { ":id": LEAD_ID, ":type": ":user-select", ":label": { ":text": "Lead" } },
        MEMBER_ID: { ":id": MEMBER_ID, ":type": ":user-multi-select", ":label": { ":text": "Member" } },
    } })
}

/// The data of a new task container of the board `board_id`.
pub fn new_container_data(board_id: impl serde::Serialize, stag: i64) -> Value {
    json!({ ":from-snapshot": { ":item-id": board_id, ":stag": stag }, ":config": default_config() })
}

/// The status options of a container's data: option id -> label.
pub fn status_labels(container: &Value) -> HashMap<String, String> {
    let mut out = HashMap::new();
    if let Some(fields) = container[":config"][":fields"].as_object() {
        for f in fields.values().filter(|f| f[":type"].as_str() == Some(":status")) {
            if let Some(options) = f[":options"].as_object() {
                for (id, o) in options {
                    if let Some(t) = o[":label"][":text"].as_str() {
                        out.insert(id.clone(), t.to_string());
                    }
                }
            }
        }
    }
    out
}

/// The status label of a task's data, given the container's labels: the
/// option it holds, or the field's default for one that holds none.
pub fn status_of(task: &Value, container: &Value, labels: &HashMap<String, String>) -> Option<String> {
    let fields = container[":config"][":fields"].as_object()?;
    let field = fields.values().find(|f| f[":type"].as_str() == Some(":status"))?;
    let id = field[":id"].as_str()?;
    let held = task[":fields"][id].as_str();
    let wanted = held.filter(|h| labels.contains_key(*h)).or_else(|| {
        if held.is_none() { field[":default-value"].as_str() } else { field[":fallback-value"].as_str() }
    })?;
    labels.get(wanted).cloned()
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn the_default_has_a_status_and_two_person_fields() {
        let c = default_config();
        let fields = c[":fields"].as_object().unwrap();
        assert_eq!(fields.len(), 3);
        assert_eq!(c[":fields"][STATUS_ID][":options"].as_object().unwrap().len(), 6);
        assert_eq!(c[":fields"][LEAD_ID][":type"], ":user-select");
        assert_eq!(c[":fields"][MEMBER_ID][":type"], ":user-multi-select");
    }

    #[test]
    fn a_task_has_the_default_status_unless_it_holds_one() {
        let container = json!({ ":config": default_config() });
        let labels = status_labels(&container);
        assert_eq!(status_of(&json!({}), &container, &labels).as_deref(), Some("Early ideas"));
        let done = json!({ ":fields": { STATUS_ID: "9661fe55-235e-4e9f-b096-64344584cd52" } });
        assert_eq!(status_of(&done, &container, &labels).as_deref(), Some("Done"));
        let gone = json!({ ":fields": { STATUS_ID: "00000000-0000-0000-0000-000000000001" } });
        assert_eq!(status_of(&gone, &container, &labels).as_deref(), Some("Active"));
    }
}
