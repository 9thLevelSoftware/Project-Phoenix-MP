Card is the 20px-radius container on `surface-container-highest`; `interactive` makes it the app's ExpressiveCard.

```jsx
<Card>Static info</Card>
<Card interactive onClick={open}>Tappable</Card>
```

Rule from the source: interactive cards (navigate, expand, select) get border + elevation + press spring; static cards get neither.
