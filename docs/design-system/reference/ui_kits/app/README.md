# App UI kit

Recreation of the Project Phoenix mobile app's Home screen ("Choose Your Workout") inside its shell, from `HomeScreen.kt`, `AnimatedActionButton.kt` and `EnhancedMainScreen.kt`.

- `index.html` — shell: TopBar with sync icon and connection pill, scrollable body on the screen gradient, BottomNav. The connection pill cycles disconnected → connecting → connected. Other tabs and destinations show a "not recreated" stub.
- `HomeScreen.jsx` — launch pad (Start Workout, Single Exercise + Routines, Cycles, Just Lift, cycle context row), weekly compliance strip with streak, Recent Activity.

The connection pill uses its compact labels (Connect / Connecting / Connected / Retry) so the full "Choose Your Workout" title fits at phone width; the app's own compact top bar also shortens the title to "Workouts" and drops the brand line, which is not applied here.

The three chips above the top bar are kit-only state toggles (active cycle, history, light theme); they are not part of the product.
