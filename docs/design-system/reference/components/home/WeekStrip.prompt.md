WeekStrip is the Monday-to-Sunday compliance row: a letter over a 10px dot per day, plus an optional flame streak pill.

```jsx
<WeekStrip active={[0, 1, 3]} today={4} streak={12} />
```

Dot states: workout = solid primary; today without workout = 30% primary with 1px primary ring; otherwise surface-variant.
