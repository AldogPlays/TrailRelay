# TrailRelay

TrailRelay lets people explore trails and navigate with saved routes and maps
when they have no network connection.

## Language

### Trails and selection

**Saved Trail**:
A trail in My Trails, either imported from a GPX file or downloaded from
Community. Its record can remain even if its **Route File** is missing or damaged.

**Route File**:
The original GPX stored on the device for a **Saved Trail**. It is the source
of the trail's geometry and is separate from any **Offline Map Package**.

**Community Preview**:
A temporary view of a Community trail on the map. Previewing a trail does
not save, replace or repair a **Route File**.

**Selected Trail**:
The one trail in focus on the map, either a **Saved Trail** or a
**Community Preview**.

**Browse**:
The map state with no **Selected Trail**, where available saved routes
appear together.

**Needs repair**:
The state of a **Saved Trail** whose **Route File** is missing or unreadable
as a valid GPX trail. The trail remains in My Trails, and each existing
**Offline Map Package** remains available independently.

**Route Repair**:
An explicit download to replace a missing or damaged Community **Route File**.
An imported trail requires reimporting its GPX instead.

### Maps and downloads

**Map Mode**:
The chosen USGS map background, one of Aerial, Hybrid or Topo.

**Offline Map Package**:
Map coverage for one trail in one **Map Mode**. It can be kept or removed
independently of the **Route File** and packages for other modes.

**Retry Download**:
A fresh attempt to create an **Offline Map Package** after the previous
attempt failed before creating one.

**Resume Download**:
Continuation of an existing, incomplete **Offline Map Package** after a
pause or a recoverable failure.
