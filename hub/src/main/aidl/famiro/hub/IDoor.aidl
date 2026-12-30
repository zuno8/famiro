package famiro.hub;

import famiro.hub.IDoorResult;

oneway interface IDoor {
    void run(String target, IDoorResult result);
}
