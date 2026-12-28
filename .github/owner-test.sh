#!/bin/bash
# the owner's sales page: closed to everybody except the owner's own Google login
F=http://127.0.0.1:5001/kukusanmy/asia-southeast1/pb_owner; A="http://127.0.0.1:9099/identitytoolkit.googleapis.com/v1/accounts"; ME=kukusanlegacy@gmail.com
ask() { curl -s -m 60 -o /tmp/o.json -w '%{http_code}' -X POST -H "Authorization: Bearer $1" "$F"; }
google() { curl -s -X POST -H 'Content-Type: application/json' "$A:signInWithIdp?key=x" -d "$(jq -n --arg b "providerId=google.com&id_token=$(jq -rn --arg e "$1" '{sub:$e,email:$e,email_verified:true}|tojson|@uri')" '{postBody:$b,requestUri:"http://localhost",returnSecureToken:true}')" | jq -r .idToken; }
N=$(ask ""); B=$(ask "abc.def.ghi"); O=$(ask "$(google someone@gmail.com)")
post() { curl -s -X POST -H 'Content-Type: application/json' "$A:$1?key=x" -d "$2"; }
signup() { post signUp "{\"email\":\"$ME\",\"password\":\"secret12\",\"returnSecureToken\":true}" | jq -r .idToken; }
# joins a Google account to an account that is already signed in
link() { post signInWithIdp "$(jq -n --arg t "$1" --arg b "providerId=google.com&id_token=$(jq -rn --arg e "$2" '{sub:$e,email:$e,email_verified:true}|tojson|@uri')" '{idToken:$t,postBody:$b,requestUri:"http://localhost",returnSecureToken:true}')" | jq -r .idToken; }
# somebody registers the owner's address with a password in another app of the project
P=$(ask "$(curl -s -X POST -H 'Content-Type: application/json' "$A:signUp?key=x" -d "{\"email\":\"$ME\",\"password\":\"secret12\",\"returnSecureToken\":true}" | jq -r .idToken)")
T=$(signup); [ "$T" = null ] && T=$(post signInWithPassword "{\"email\":\"$ME\",\"password\":\"secret12\",\"returnSecureToken\":true}" | jq -r .idToken)
# ... and joins a Google account of their own to it: still not the owner
X=$(link "$T" thief@gmail.com); [ "${#X}" -gt 100 ] || echo "link failed"; H=$(ask "$X"); post delete "{\"idToken\":\"$X\"}" >/dev/null
# the real owner once registered with a password and joined Google later
L=$(ask "$(link "$(signup)" $ME)")
D=$(ask "$(google Kukusan.Legacy@gmail.com)"); Y=$(ask "$(google $ME)"); echo "no login $N, fake $B, other $O, password $P, hijack $H, joined $L, dots $D, owner $Y"; jq -c '{paid,rm,total,promo,n:(.orders|length),first:.orders[0],agreed:([.orders[]|select(.agreedAt>0)]|length)}' /tmp/o.json
[ "$N$B$O$P$H$L$D$Y" = 401401403403403200200200 ] && [ "$(jq '.paid>=1 and .rm==.paid*12 and .total>=2 and (.orders|length)==.total and (.orders|all(has("dev")|not)) and (.orders|any(.terms==2 and .agreedAt>1766000000000))' /tmp/o.json)" = true ] && echo "OWNER OK"
