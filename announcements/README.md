# Announcements about the moon

`moon.json` corrects the Hijri date of the app for a country after the moon was seen or not seen there. The app reads it when it looks for a
new version, and applies each entry once; a correction made by hand afterwards stays.

```json
{ "PK": { "from": "2027-02-08", "offset": -1 } }
```

`from` is the day of the announcement, `offset` the number of days (-3 to 3) by which the calculated date moves. Enter only what the
official committee of the country has announced, and name the source in the commit.
