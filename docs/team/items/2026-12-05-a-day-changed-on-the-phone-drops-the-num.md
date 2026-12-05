# A day changed on the phone drops the numbers of all days

- **A day changed on the phone drops the numbers of all days** (donald 05.12., proven on main d9e9e811c): the day ends are
  part of the key part "days" (PlanCode.kt:370), the trip's content key changes, tag 10 and the overview line go
  (MultiDaySlice.kt:375–384), every day shows "wird noch gerechnet" and the phone routes the whole trip in the background
  (MultiDaySlice.kt:397). With fixed day ends on the phone a change in day 3 cannot touch the other days → bind the numbers
  per day, not per trip. **Owner 05.12. 09:42: build it** ("genauso wie dein Vorschlag … Ansonsten kommen wir in Teufelsküche"): a change of one
  day on the phone touches only that day – ends stay, the other days' numbers and line stay, and (owner 09:45, card) only the two ends of the changed
  day turn blue; all other ends stay grey – no hidden "grey but held" state (planner side read by HP: it saves only on
  click, re-spreads on open for display, WebDays.kt:381–390). Step 1: ONE format proposal from HP +
  donald to the captain before anyone builds.
