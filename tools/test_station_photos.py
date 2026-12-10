import sys, types
sys.modules['psycopg'] = types.ModuleType('psycopg')
sys.path.insert(0, str(__import__("pathlib").Path(__file__).parent))
import station_photos as sp
assert sp.norm("Estação Ferroviária de Aveiro") == "aveiro", sp.norm("Estação Ferroviária de Aveiro")
assert sp.norm("Granja do Ulmeiro - Alfarelos") == "granja ulmeiro alfarelos"
items = [
  {"qid":"Q1","label":"Estação Ferroviária de Aveiro","file":"a.jpg","lat":40.6436,"lon":-8.6400},
  {"qid":"Q2","label":"Apeadeiro de Esgueira","file":"e.jpg","lat":40.6500,"lon":-8.6290},
  {"qid":"Q3","label":"Estação Ferroviária de Coimbra","file":"c.jpg","lat":40.2090,"lon":-8.4330},
  {"qid":"Q4","label":"Estação Ferroviária de Coimbra-B","file":"cb.jpg","lat":40.2230,"lon":-8.4410},
]
st = [("94-1","Aveiro",40.6435,-8.6398),("94-2","Esgueira",40.6502,-8.6300),("94-3","Coimbra-B",40.2226,-8.4415),
      ("94-4","Coimbra",40.2092,-8.4335),("94-5","Longe",41.0,-8.0),("94-6","Sem coords",None,None)]
m = sp.match(st, items)
print({k: v["qid"] for k, v in m.items()})
assert {k: v["qid"] for k, v in m.items()} == {"94-1":"Q1","94-2":"Q2","94-3":"Q4","94-4":"Q3"}
print("ok")
