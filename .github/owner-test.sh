#!/bin/bash
# the owner's sales page: closed to everybody except the owner's own Google login
F=http://127.0.0.1:5001/kukusanmy/asia-southeast1/pb_owner; A="http://127.0.0.1:9099/identitytoolkit.googleapis.com/v1/accounts"; ME=kukusanlegacy@gmail.com
ask() { curl -s -m 60 -o /tmp/o.json -w '%{http_code}' -X POST -H "Authorization: Bearer $1" "$F"; }
google() { curl -s -X POST -H 'Content-Type: application/json' "$A:signInWithIdp?key=x" -d "$(jq -n --arg b "providerId=google.com&id_token=$(jq -rn --arg e "$1" '{sub:$e,email:$e,email_verified:true}|tojson|@uri')" '{postBody:$b,requestUri:"http://localhost",returnSecureToken:true}')" | jq -r .idToken; }
N=$(ask ""); B=$(ask "abc.def.ghi"); O=$(ask "$(google someone@gmail.com)")
# somebody registers the owner's address with a password in another app of the project
P=$(ask "$(curl -s -X POST -H 'Content-Type: application/json' "$A:signUp?key=x" -d "{\"email\":\"$ME\",\"password\":\"secret12\",\"returnSecureToken\":true}" | jq -r .idToken)")
D=$(ask "$(google Kukusan.Legacy@gmail.com)"); Y=$(ask "$(google $ME)"); echo "no login $N, fake $B, other $O, password $P, dots $D, owner $Y"; jq -c '{paid,rm,total,promo,n:(.orders|length),first:.orders[0]}' /tmp/o.json
[ "$N$B$O$P$D$Y" = 401401403403200200 ] && [ "$(jq '.paid>=1 and .rm==.paid*12 and .total>=2 and (.orders|length)==.total and (.orders|all(has("dev")|not))' /tmp/o.json)" = true ] && echo "OWNER OK"
