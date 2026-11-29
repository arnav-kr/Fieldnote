// Illustrative episodes from Nov 19. Positions are schematic. Heart rate is a sampled reading.
const weekday=[
 [480,'Home','Morning','Seated','Portrait','Weather','Forecast',64,42,117],
 [510,'On the way','Commute','Walking','Portrait','Maps','Directions',98,77,104],
 [555,'College','Morning stop','Seated','Flat','Screen off','Phone resting',68,148,65],
 [730,'Outside','Break','Walking','Portrait','Music','Now playing',104,172,90],
 [800,'College','Afternoon','Seated','Landscape','YouTube','Video playlist',72,148,65],
 [1000,'College','Leave college','Walking','Portrait','Maps','Route to gym',89,148,65],
 [1015,'On the way','Walk to gym','Walking','Portrait','Music','Now playing',102,200,43],
 [1030,'Gym','Workout','Standing','Flat','Clock','Workout timer',123,277,79],
 [1110,'Gym','Leave gym','Walking','Portrait','Maps','Route home',97,277,79],
 [1140,'On the way','Walk home','Walking','Portrait','Music','Now playing',101,216,143],
 [1175,'On the way','Near home','Walking','Portrait','Maps','Route home',95,103,157],
 [1200,'Home','Arrive home','Seated','Flat','Screen off','Phone resting',71,42,117],
 [1270,'Home','Cooking video','Seated','Landscape','YouTube','Recipe video',67,42,117]
];

const neighborhoodDay=[
 [480,'Apartment','Morning','Seated','Flat','Weather','Forecast',66,48,140],
 [515,'Market street','Errands','Walking','Portrait','Maps','Shopping route',91,80,131],
 [548,'Market','Shopping','Standing','Portrait','Notes','Shopping list',83,207,90],
 [595,'Riverside','Returning','Walking','Portrait','Music','Now playing',96,253,142],
 [650,'Apartment','Back home','Seated','Flat','Screen off','Phone resting',69,48,140]
];
const neighborhood=new URLSearchParams(location.search).get('day')==='neighborhood';
const episodes=neighborhood?neighborhoodDay:weekday;
const stepSamples=neighborhood?[95,290,1980,2650,5030]:[80,145,1580,1790,3010,3250,4110,4970,5650,6820,8060,8890,8940];
