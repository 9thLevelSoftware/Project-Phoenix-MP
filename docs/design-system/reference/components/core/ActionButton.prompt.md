ActionButton is the big full-width launch button from the Home screen (AnimatedActionButton in the app).

```jsx
<ActionButton variant="primary" icon="play_arrow" iconAnimation="pulse" label="Start Workout" supportingText="Push Day A" />
<ActionButton icon="loop" iconAnimation="rotate" label="Cycles" height={60} />
<ActionButton variant="fire" icon="local_fire_department" label="Just Lift" />
```

- Always full width of its container; put two in a flex row with 8px gap for paired shortcuts.
- Press scales to 0.97 with a bouncy spring. No hover state (touch UI).
- `fire` is reserved for Just Lift — one per screen.
